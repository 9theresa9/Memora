package com.jianzhang.journal.archive.adapter.web;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.archive.application.MemoryModels;
import com.jianzhang.journal.archive.application.MemoryService;
import com.jianzhang.journal.archive.domain.ArchiveModels;
import com.jianzhang.journal.backup.ExportService;
import com.jianzhang.journal.media.application.PhotoAssets;
import com.jianzhang.journal.shared.ArchiveProblem;

import java.lang.reflect.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Exercises real SQL on both H2 and, through the subclass, MySQL. */
@SpringBootTest
class EntryListQueryTest {
    @Autowired WebApplicationContext context;
    @Autowired ArchiveService archive;
    @Autowired PhotoAssets assets;
    @Autowired ExportService exports;
    @Autowired JdbcTemplate db;
    final JsonMapper json = new JsonMapper();
    MockMvc mvc;
    String owner;

    @BeforeEach void setup() {
        owner = "entry-list-" + UUID.randomUUID();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test void cardQueriesKeepSearchAndPaginationWithoutShippingLongText() throws Exception {
        String body="简".repeat(319)+"🌊"+"章".repeat(49680)+"needle";
        String id=entry(owner,null,"Card","DAY",LocalDate.of(2026,1,1));
        db.update("UPDATE entries SET body=?,feelings=? WHERE id=?",body,"private feelings",id);
        String active=photo(id,false,0);
        photo(id,true,1);
        reflection(owner,id,"private note",LocalDateTime.of(2026,2,1,0,0));
        photo(entry("foreign-"+owner,null,"Other","DAY",LocalDate.of(2026,1,1)),false,0);
        mvc.perform(get("/api/backups/status").with(user(owner))).andExpect(jsonPath("$.photoBytes").value(6));
        var compact=mvc.perform(get("/api/entries").param("view","cards").param("q","needle").with(user(owner)))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.items[0].entry.id").value(id)).andExpect(jsonPath("$.items[0].entry.feelings").value(""))
            .andExpect(jsonPath("$.items[0].reflections").isEmpty()).andExpect(jsonPath("$.items[0].removedPhotos").isEmpty())
            .andExpect(jsonPath("$.items[0].photos[0].id").value(active))
            .andReturn().getResponse().getContentAsByteArray();
        assertThat(compact.length).isLessThan(2000);
        var full=mvc.perform(get("/api/entries").param("q","needle").with(user(owner)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(compact.length*50).isLessThan(full.length);
        System.out.printf("Synthetic UTF-8 list response %d bytes, card %d bytes%n",full.length,compact.length);
        var excerpt=json.readTree(compact).get("items").get(0).get("entry").get("body").asString();
        assertThat(body).startsWith(excerpt);
        mvc.perform(get("/api/home").param("view","cards").with(user(owner)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.recentEntries[0].body").value(excerpt));
        mvc.perform(get("/api/entries").with(user(owner))).andExpect(jsonPath("$.items[0].entry.body").value(body))
            .andExpect(jsonPath("$.items[0].reflections[0].body").value("private note"));
        archive.setHighlight(owner,id,0,true);
        assertThat(archive.entry(owner,id,false).body()).isEqualTo(body);
        assertThat(archive.entry(owner,id,false).feelings()).isEqualTo("private feelings");
    }

    @ParameterizedTest(name="{0} entries keep the same bounded page-query cost")
    @ValueSource(ints={0,1,20,21})
    void pageQueriesAreBoundedAndLoadOnlyVisibleOwnedMetadata(int count) throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i=0;i<count;i++) {
            String id = entry(owner, null, "Entry " + i, "DAY", LocalDate.of(2024,1,1).plusDays(i));
            ids.add(id);
            photo(id, false, 0); photo(id, true, 1);
            reflection(owner, id, "Reflection " + i, LocalDateTime.of(2024,2,1,0,0));
        }
        String foreign = entry("foreign-" + owner, null, "Private foreign entry", "DAY", LocalDate.of(2025,1,1));
        photo(foreign, false, 0);
        reflection("foreign-" + owner, foreign, "Private foreign reflection", LocalDateTime.of(2025,1,1,0,0));

        QueryLog queries = new QueryLog(db.getDataSource());
        ApiController controller = new ApiController(new ArchiveService(new JdbcTemplate(queries), assets, new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveReadRepository(new JdbcTemplate(queries)),new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveOverviewQueries(new JdbcTemplate(queries))), exports);
        ApiController.Page page = controller.entries(() -> owner, "", null, "", "", false, false, 0,"");
        List<String> expected = new ArrayList<>(ids); Collections.reverse(expected);
        assertThat(page.items()).extracting(item -> item.entry().id()).containsExactlyElementsOf(expected.stream().limit(20).toList());
        assertThat(page.page()).isZero();
        assertThat(page.hasNext()).isEqualTo(count > 20);
        assertThat(queries.executions).as("one page query plus two batched metadata queries, independent of entry count")
            .hasSize(count == 0 ? 1 : 3);
        for (QueryLog.Execution execution : queries.executions) {
            assertThat(execution.parameters()).as("every read must bind the authenticated owner").containsValue(owner);
            assertThat(execution.columns()).doesNotContain("image_data", "thumbnail_data", "asset_id");
            // The viewer needs MIME metadata to choose a browser-safe preview for HEIF.
            // Do not permit any image bytes or storage identifiers in this projection.
            if (execution.columns().contains("content_type"))
                assertThat(execution.columns()).containsExactly("entry_id", "id", "deleted_at", "content_type");
            assertThat(execution.parameters()).doesNotContainValue(foreign);
            if (count > 20) assertThat(execution.parameters()).as("the lookahead row must not load associations").doesNotContainValue(ids.getFirst());
        }
        assertThat(queries.executions.stream().filter(execution -> execution.columns().contains("content_type")).count())
            .isEqualTo(count == 0 ? 0L : 1L);
        for (ApiController.EntryDetail item : page.items()) {
            assertThat(item.photos()).hasSize(1).extracting(ArchiveModels.Photo::contentType).containsExactly("image/png");
            assertThat(item.removedPhotos()).hasSize(1).extracting(ArchiveModels.Photo::contentType).containsExactly("image/png");
            assertThat(item.reflections()).hasSize(1);
        }
        JsonNode response = list(get("/api/entries"));
        assertThat(response.path("items").size()).isEqualTo(Math.min(count,20));
        assertThat(response.path("hasNext").asBoolean()).isEqualTo(count > 20);
        if (count > 20) {
            JsonNode second = list(get("/api/entries").param("page","1"));
            assertThat(second.at("/items/0/entry/id").asString()).isEqualTo(ids.getFirst());
            assertThat(second.path("items").size()).isEqualTo(1);
            assertThat(second.path("hasNext").asBoolean()).isFalse();
        }
    }

    @Test void listPreservesCompleteDetailJsonDatePrecisionAndAssociationOrder() throws Exception {
        String stage = stage(owner);
        List<String> ids = new ArrayList<>();
        for (String precision : List.of("DAY","MONTH","YEAR","UNKNOWN"))
            ids.add(entry(owner, stage, "Dates " + precision, precision, LocalDate.of(2024,7,19)));
        String id = ids.getFirst();
        String later = photo(id, false, 2), early = photo(id, false, 0), removed = photo(id, true, 1);
        String rLate = reflection(owner,id,"Later 🌱",LocalDateTime.of(2050,1,2,23,59,59,987654000));
        String rEarly = reflection(owner,id,"Earlier",LocalDateTime.of(2020,12,31,23,59,59,123456000));
        String rTie = reflection(owner,id,"Same time",LocalDateTime.of(2020,12,31,23,59,59,123456000));
        List<String> orderedReflections = new ArrayList<>(List.of(rEarly,rTie));
        Collections.sort(orderedReflections); orderedReflections.add(rLate);
        archive.reflect(owner,stage,null,"Stage-only reflection",UUID.randomUUID().toString());

        JsonNode response = list(get("/api/entries"));
        assertThat(entryIds(response)).containsExactlyElementsOf(ids);
        for (int i=0;i<ids.size();i++) {
            JsonNode detail = detail(ids.get(i), false);
            assertThat(response.path("items").get(i)).as("all detail fields and list ordering remain unchanged").isEqualTo(detail);
        }
        JsonNode first = response.path("items").get(0);
        assertThat(childIds(first.path("photos"))).containsExactly(early,later);
        assertThat(childIds(first.path("removedPhotos"))).containsExactly(removed);
        assertThat(childIds(first.path("reflections"))).containsExactlyElementsOf(orderedReflections);
        assertThat(first.at("/reflections/0/createdAt").asString()).isEqualTo("2020-12-31");
        assertThat(first.at("/reflections/2/createdAt").asString()).isEqualTo("2050-01-02");
        assertThat(response.at("/items/1/entry/occurredOn").asString()).isEqualTo("2024-07-01");
        assertThat(response.at("/items/2/entry/occurredOn").asString()).isEqualTo("2024-01-01");
        assertThat(response.at("/items/3/entry/occurredOn").isNull()).isTrue();
        assertThat(response.at("/items/3/photos").size()).isZero();
        assertThat(response.at("/items/3/reflections").size()).isZero();
        assertThat(response.at("/items/3/removedPhotos").size()).isZero();
    }

    @Test void searchFiltersTrashAndPageBoundsRetainTheirContract() throws Exception {
        String stage = stage(owner), otherStage = stage(owner), foreignStage = stage("foreign-" + owner);
        String chosen = entry(owner,stage,"Literal %_! Needle", "DAY",LocalDate.of(2024,7,19));
        db.update("UPDATE entries SET highlight=TRUE,category='WORK' WHERE id=?",chosen);
        entry(owner,stage,"Wrong category", "DAY",LocalDate.of(2024,7,19));
        entry(owner,otherStage,"Literal %_! Needle", "DAY",LocalDate.of(2024,7,19));
        String trashed = entry(owner,stage,"Trashed", "UNKNOWN",null);
        photo(trashed,false,0); photo(trashed,true,1);
        reflection(owner,trashed,"Still present in trash",LocalDateTime.of(2024,1,1,0,0));
        archive.changeTrash(owner,trashed,0,true);

        assertThat(entryIds(list(get("/api/entries").param("q","literal %_! needle").param("year","2024")
            .param("category","WORK").param("stageId",stage).param("highlight","true")))).containsExactly(chosen);
        QueryLog queries = new QueryLog(db.getDataSource());
        ApiController controller = new ApiController(new ArchiveService(new JdbcTemplate(queries), assets, new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveReadRepository(new JdbcTemplate(queries)),new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveOverviewQueries(new JdbcTemplate(queries))), exports);
        assertThat(controller.entries(() -> owner,"literal %_! needle",2024,"WORK",stage,true,false,0,"").items()).hasSize(1);
        assertThat(queries.executions).as("stage ownership validation adds one query").hasSize(4);
        JsonNode trash = list(get("/api/entries").param("trash","true"));
        assertThat(entryIds(trash)).containsExactly(trashed);
        assertThat(trash.path("items").get(0)).isEqualTo(detail(trashed,true));
        assertThat(entryIds(list(get("/api/entries")))).doesNotContain(trashed);
        assertThat(list(get("/api/entries").param("page","-10")).path("page").asInt()).isZero();
        JsonNode beyond = list(get("/api/entries").param("page","2147483647"));
        assertThat(beyond.path("page").asInt()).isEqualTo(100000);
        assertThat(beyond.path("items").size()).isZero();
        assertThat(beyond.path("hasNext").asBoolean()).isFalse();
        mvc.perform(get("/api/entries").with(user(owner)).param("stageId",foreignStage)).andExpect(status().isNotFound());
        mvc.perform(get("/api/entries").with(user(owner)).param("category","UNKNOWN")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/entries").with(user(owner)).param("year","10000")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/entries").with(user(owner)).param("q","x".repeat(201))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/entries")).andExpect(status().isUnauthorized());
    }

    @Test void removedAndRestoredPhotosRemainOrderedAndSixPhotoLimitIsUnchanged() throws Exception {
        String id = entry(owner,null,"Photo lifecycle","UNKNOWN",null);
        List<String> photos = new ArrayList<>();
        for (int i=0;i<6;i++) photos.add(photo(id,false,i));
        String removed = photo(id,true,6);
        assertThat(childIds(list(get("/api/entries")).at("/items/0/photos"))).containsExactlyElementsOf(photos);
        assertThatThrownBy(() -> archive.restorePhoto(owner,id,removed,0)).isInstanceOf(ArchiveProblem.class);
        assertThat(archive.entry(owner,id,false).version()).isZero();
        archive.removePhoto(owner,id,photos.get(2),0);
        JsonNode afterRemove = list(get("/api/entries")).at("/items/0");
        assertThat(afterRemove).isEqualTo(detail(id,false));
        assertThat(childIds(afterRemove.path("removedPhotos"))).containsExactly(photos.get(2),removed);
        archive.restorePhoto(owner,id,photos.get(2),1);
        JsonNode restored = list(get("/api/entries")).at("/items/0");
        assertThat(restored).isEqualTo(detail(id,false));
        assertThat(childIds(restored.path("photos"))).containsExactlyElementsOf(photos);
        assertThat(restored.at("/entry/version").asLong()).isEqualTo(2);
        mvc.perform(get("/api/entries/"+id).with(user("foreign-"+owner))).andExpect(status().isNotFound());
    }

    @Test void ownerScopeExcludesForeignAssociationsAndRejectsInconsistentOwners() throws Exception {
        String own = entry(owner,null,"Owned entry","UNKNOWN",null);
        String foreignOwner = "foreign-" + owner;
        String foreign = entry(foreignOwner,null,"Foreign entry","UNKNOWN",null);
        String ownPhoto = photo(own,false,0), foreignPhoto = photo(foreign,false,0);
        String ownReflection = reflection(owner,own,"Owned reflection",LocalDateTime.of(2024,1,1,0,0));
        String foreignReflection = reflection(foreignOwner,foreign,"Foreign reflection",LocalDateTime.of(2024,1,1,0,0));
        // MySQL enforces owner consistency in its foreign key; legacy H2 can contain inconsistent rows.
        try (Connection connection = db.getDataSource().getConnection()) {
            if (connection.getMetaData().getDatabaseProductName().equals("H2")) {
                reflection(foreignOwner,own,"Inconsistent foreign reflection",LocalDateTime.of(2024,1,1,0,0));
            } else {
                assertThatThrownBy(() -> reflection(foreignOwner,own,"Inconsistent foreign reflection",LocalDateTime.of(2024,1,1,0,0)))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            }
        }
        JsonNode page = list(get("/api/entries"));
        assertThat(entryIds(page)).containsExactly(own);
        assertThat(childIds(page.at("/items/0/photos"))).containsExactly(ownPhoto);
        assertThat(childIds(page.at("/items/0/reflections"))).containsExactly(ownReflection);
        assertThat(page.toString()).doesNotContain(foreign,foreignPhoto,foreignReflection,"Inconsistent foreign reflection");
        var associations = archive.entryAssociations(owner,List.of(archive.entry(owner,own,false),archive.entry(foreignOwner,foreign,false)),false);
        assertThat(associations.get(own).photos()).extracting(ArchiveModels.Photo::id).containsExactly(ownPhoto);
        assertThat(associations.get(own).reflections()).extracting(ArchiveModels.Reflection::id).containsExactly(ownReflection);
        assertThat(associations.get(foreign).photos()).isEmpty();
        assertThat(associations.get(foreign).removedPhotos()).isEmpty();
        assertThat(associations.get(foreign).reflections()).isEmpty();
    }

    @Test void fragmentAndTopicQueriesStayBoundedAndPrivate() {
        String topic=UUID.randomUUID().toString();
        db.update("INSERT INTO topics(id,owner,title,description,submission_key) VALUES(?,?,?,'',?)",topic,owner,"Read test",topic);
        List<String> ids=new ArrayList<>();
        for(int i=0;i<12;i++){
            String id=entry(owner,null,"Entry "+i,"UNKNOWN",null);
            ids.add(id);
            db.update("INSERT INTO topic_entries(id,owner,topic_id,entry_id,position_index) VALUES(?,?,?,?,?)",id,owner,topic,id,i);
            db.update("INSERT INTO fragments(id,owner,body,date_precision,submission_key) VALUES(?,?,?,'UNKNOWN',?)",id,owner,"Item",id);
            for(boolean removed:List.of(true,false))
                db.update("INSERT INTO fragment_photos(id,fragment_id,content_type,image_data,deleted_at) VALUES(?,?,?,?,?)",
                    UUID.randomUUID().toString(),id,"image/png",new byte[]{1},removed?LocalDateTime.now():null);
        }
        db.update("UPDATE entries SET deleted_at=CURRENT_TIMESTAMP WHERE id=?",ids.get(1));
        db.update("UPDATE fragments SET deleted_at=CURRENT_TIMESTAMP WHERE id=?",ids.get(2));
        var log=new QueryLog(db.getDataSource());
        var jdbc=new JdbcTemplate(log);
        var reads=new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveReadRepository(jdbc);
        var service=new ArchiveService(jdbc,assets,reads,new com.jianzhang.journal.archive.adapter.jdbc.JdbcArchiveOverviewQueries(jdbc));
        var memory=new MemoryService(jdbc,service,assets);
        var fragments=memory.fragments(owner,false);
        assertThat(fragments).hasSize(11).allSatisfy(item->{
            assertThat(item.photos()).hasSize(1);
            assertThat(item.removedPhotos()).hasSize(1);
            assertThat(item.photos()).doesNotContainAnyElementsOf(item.removedPhotos());
        });
        assertThat(log.executions).hasSize(2).allSatisfy(query->{
            assertThat(query.parameters()).containsValue(owner);
            assertThat(query.columns()).doesNotContain("image_data","thumbnail_data","asset_id");
        });
        log.executions.clear();
        var links=memory.topicDetail(owner,topic).entries();
        assertThat(links).extracting(MemoryModels.TopicEntry::entryId).containsExactlyElementsOf(ids);
        assertThat(links.get(1).unavailable()).isTrue();
        assertThat(links.get(1).entry()).isNull();
        assertThat(links.getFirst().entry().title()).isEqualTo("Entry 0");
        assertThat(log.executions).hasSize(2).allSatisfy(query->assertThat(query.parameters()).containsValue(owner));
        assertThat(memory.fragments(owner,true)).singleElement().satisfies(item->{
            assertThat(item.fragment().id()).isEqualTo(ids.get(2));
            assertThat(item.photos()).hasSize(1);
        });
        assertThat(memory.fragments("foreign-"+owner,false)).isEmpty();
        assertThat(reads.findTopicEntries("foreign-"+owner,topic)).isEmpty();
        assertThat(reads.findRecentEntries(owner)).hasSize(3);
        log.executions.clear();
        new ApiController(service,exports).entry(ids.getFirst(),false,()->owner);
        assertThat(log.executions).hasSize(3);
    }

    @Test void equalEntryAndPhotoTimestampsKeepTheIdTieBreakOrder() throws Exception {
        String first = entry(owner,null,"Same date one","DAY",LocalDate.of(2024,1,1));
        String second = entry(owner,null,"Same date two","DAY",LocalDate.of(2024,1,1));
        db.update("UPDATE entries SET created_at=? WHERE owner=?",LocalDateTime.of(2024,1,1,0,0),owner);
        List<String> expectedEntries = new ArrayList<>(List.of(first,second)); Collections.sort(expectedEntries);
        String one = photo(expectedEntries.getFirst(),false,0), two = photo(expectedEntries.getFirst(),false,0);
        List<String> expectedPhotos = new ArrayList<>(List.of(one,two)); Collections.sort(expectedPhotos);
        JsonNode page = list(get("/api/entries"));
        assertThat(entryIds(page)).containsExactlyElementsOf(expectedEntries);
        assertThat(childIds(page.at("/items/0/photos"))).containsExactlyElementsOf(expectedPhotos);
    }

    private JsonNode list(MockHttpServletRequestBuilder request) throws Exception {
        return json.readTree(mvc.perform(request.with(user(owner))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private JsonNode detail(String id,boolean trash) throws Exception {
        return list(get("/api/entries/"+id).param("trash",Boolean.toString(trash)));
    }
    private List<String> entryIds(JsonNode page) {
        List<String> ids = new ArrayList<>(); page.path("items").forEach(item -> ids.add(item.at("/entry/id").asString())); return ids;
    }
    private List<String> childIds(JsonNode items) {
        List<String> ids = new ArrayList<>(); items.forEach(item -> ids.add(item.path("id").asString())); return ids;
    }
    private String entry(String who,String stage,String title,String precision,LocalDate date) {
        Forms.EntryForm form = new Forms.EntryForm();
        form.setStageId(stage); form.setTitle(title); form.setBody("Body 🌊"); form.setFeelings("Feelings");
        form.setMood("Thoughtful"); form.setPlace("Somewhere"); form.setTags("tag,标签");
        form.setPrecision(precision); form.setOccurredOn(date);
        return archive.saveEntry(who,null,form,List.of());
    }
    private String stage(String who) {
        Forms.StageForm form = new Forms.StageForm(); form.setTitle("A chapter"); return archive.saveStage(who,null,form);
    }
    private String photo(String id,boolean removed,int order) {
        String photo = UUID.randomUUID().toString();
        db.update("INSERT INTO photos(id,entry_id,content_type,image_data,created_at,deleted_at) VALUES(?,?,?,?,?,?)",
            photo,id,"image/png",new byte[]{1,2,3},LocalDateTime.of(2024,1,1,0,0).plusSeconds(order),removed?LocalDateTime.of(2024,2,1,0,0):null);
        return photo;
    }
    private String reflection(String who,String id,String body,LocalDateTime created) {
        String reflection = UUID.randomUUID().toString();
        db.update("INSERT INTO reflections(id,owner,entry_id,body,submission_key,created_at) VALUES(?,?,?,?,?,?)",
            reflection,who,id,body,UUID.randomUUID().toString(),created);
        return reflection;
    }

    /** Observe actual JDBC executions and projected columns without mocking their behavior. */
    static final class QueryLog extends DelegatingDataSource {
        record Execution(String sql,Map<Integer,Object> parameters,List<String> columns) {}
        final List<Execution> executions = new ArrayList<>();
        QueryLog(DataSource source) { super(source); }
        @Override public Connection getConnection() throws SQLException { return connection(super.getConnection()); }
        @Override public Connection getConnection(String user,String password) throws SQLException { return connection(super.getConnection(user,password)); }
        private Connection connection(Connection actual) {
            return proxy(Connection.class,(method,args) -> {
                Object result = invoke(actual,method,args);
                if (result instanceof PreparedStatement statement && method.getName().equals("prepareStatement"))
                    return statement(statement,(String)args[0]);
                if (result instanceof Statement statement && method.getName().equals("createStatement"))
                    return proxy(Statement.class,(query,queryArgs) -> {
                        Object value = invoke(statement,query,queryArgs);
                        if (query.getName().equals("executeQuery") && value instanceof ResultSet rows)
                            record((String)queryArgs[0],Map.of(),rows);
                        return value;
                    });
                return result;
            });
        }
        private PreparedStatement statement(PreparedStatement actual,String sql) {
            Map<Integer,Object> parameters = new LinkedHashMap<>();
            return proxy(PreparedStatement.class,(method,args) -> {
                if (method.getName().startsWith("set") && args != null && args.length > 1 && args[0] instanceof Integer index)
                    parameters.put(index,args[1]);
                Object result = invoke(actual,method,args);
                if (method.getName().equals("executeQuery") && result instanceof ResultSet rows) record(sql,parameters,rows);
                return result;
            });
        }
        private void record(String sql,Map<Integer,Object> parameters,ResultSet rows) throws SQLException {
            List<String> columns = new ArrayList<>(); ResultSetMetaData metadata = rows.getMetaData();
            for (int i=1;i<=metadata.getColumnCount();i++) columns.add(metadata.getColumnLabel(i).toLowerCase(Locale.ROOT));
            executions.add(new Execution(sql,new LinkedHashMap<>(parameters),columns));
        }
        @FunctionalInterface interface Call { Object invoke(Method method,Object[] args) throws Throwable; }
        private static <T> T proxy(Class<T> type,Call call) {
            return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(ignored,method,args) -> call.invoke(method,args)));
        }
        private static Object invoke(Object actual,Method method,Object[] args) throws Throwable {
            try { return method.invoke(actual,args); } catch (InvocationTargetException error) { throw error.getCause(); }
        }
    }
}
