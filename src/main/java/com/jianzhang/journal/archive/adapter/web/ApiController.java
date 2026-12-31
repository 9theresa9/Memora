package com.jianzhang.journal.archive.adapter.web;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.archive.application.Forms;
import com.jianzhang.journal.archive.port.ArchiveReadRepository.Shortcut;
import com.jianzhang.journal.backup.ExportService;
import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.shared.InvalidForm;
import com.jianzhang.journal.shared.adapter.web.ApiSupport;

import java.time.LocalDate;
import static com.jianzhang.journal.archive.domain.ArchiveModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api")
public class ApiController {
    private final ArchiveService archive;
    private final ExportService exports;
    public ApiController(ArchiveService archive, ExportService exports) { this.archive = archive; this.exports = exports; }

    // Legacy forms generate fresh keys and default versions for server-rendered forms.
    // API clients must send them explicitly so uncertain retries and stale edits stay safe.
    public static final class StageRequest extends Forms.StageForm {
        private boolean versionProvided, submissionKeyProvided;
        @Override public void setVersion(long value) { super.setVersion(value); versionProvided = true; }
        @Override public void setSubmissionKey(String value) { super.setSubmissionKey(value); submissionKeyProvided = true; }
        void validateIntent(String id) {
            if (id == null) InvalidForm.require(submissionKeyProvided, "submissionKey", "请提供本次提交的唯一标识。");
            else InvalidForm.require(versionProvided, "version", "请提供当前记录的版本。");
        }
    }

    public static final class EntryRequest extends Forms.EntryForm {
        private boolean versionProvided, submissionKeyProvided;
        @Override public void setVersion(long value) { super.setVersion(value); versionProvided = true; }
        @Override public void setSubmissionKey(String value) { super.setSubmissionKey(value); submissionKeyProvided = true; }
        void validateIntent(String id) {
            if (id == null) InvalidForm.require(submissionKeyProvided, "submissionKey", "请提供本次提交的唯一标识。");
            else InvalidForm.require(versionProvided, "version", "请提供当前记录的版本。");
        }
    }

    public record EntryDetail(Entry entry, List<Photo> photos, List<Reflection> reflections, List<Photo> removedPhotos) {}
    public record StageDetail(Stage stage, List<Entry> entries, List<Reflection> reflections) {}
    public record Page(List<EntryDetail> items, int page, boolean hasNext) {}
    public record Home(List<Stage> stages, List<Entry> recentEntries, ReflectionPreview latestReflection,List<Shortcut> anniversaries) {}
    public record Review(int year, List<Integer> years, long total, long highlights, long stageCount,
                         List<Count> categoryCounts, List<Entry> entries) {}
    public record ReflectionRequest(@NotBlank @Size(max=50000) String body, @NotBlank @Size(max=36) String submissionKey) {}
    public record VersionRequest(@NotNull @Min(0) Long version) {}

    @GetMapping("/csrf") Map<String,String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }
    @GetMapping("/session") Map<String,String> session(Principal principal) { return Map.of("username", principal.getName()); }

    @GetMapping("/home") Home home(Principal principal,@RequestParam(defaultValue="") String view) {
        String owner = principal.getName();
        return new Home(archive.stages(owner), archive.recentEntries(owner,"cards".equals(view)),
            archive.latestReflection(owner).orElse(null),archive.anniversaries(owner));
    }
    @GetMapping("/suggestions") List<Shortcut> suggestions(Principal principal,@RequestParam(defaultValue="") String q,
        @RequestParam(required=false) LocalDate day){
        return archive.suggestions(principal.getName(),q,day);
    }
    @GetMapping("/stages") List<Stage> stages(Principal principal) { return archive.stages(principal.getName()); }
    @GetMapping("/stages/{id}") StageDetail stage(@PathVariable String id, Principal principal) { return stageDetail(principal.getName(), id); }

    @GetMapping("/entries") Page entries(Principal principal, @RequestParam(defaultValue="") String q,
        @RequestParam(required=false) Integer year, @RequestParam(defaultValue="") String category,
        @RequestParam(defaultValue="") String stageId, @RequestParam(defaultValue="false") boolean highlight,
        @RequestParam(defaultValue="false") boolean trash, @RequestParam(defaultValue="0") int page,
        @RequestParam(defaultValue="") String view) {
        boolean cards="cards".equals(view);
        String owner = principal.getName();
        int boundedPage = Math.max(0, Math.min(page, 100000));
        List<Entry> rows = archive.entries(owner, q, year, category, stageId, highlight, trash, boundedPage,cards);
        List<Entry> visible = rows.stream().limit(20).toList();
        return new Page(details(owner,visible,cards),boundedPage,rows.size()>20);
    }
    private List<EntryDetail> details(String owner,List<Entry> visible,boolean cards){
        Map<String,ArchiveService.EntryAssociations> associations = archive.entryAssociations(owner,visible,cards);
        return visible.stream().map(entry -> {
            ArchiveService.EntryAssociations details = associations.get(entry.id());
            return new EntryDetail(entry, details.photos(), details.reflections(), details.removedPhotos());
        }).toList();
    }
    @GetMapping("/entries/{id}") EntryDetail entry(@PathVariable String id, @RequestParam(defaultValue="false") boolean trash,
        Principal principal) {
        return entryDetail(principal.getName(), archive.entry(principal.getName(), id, trash));
    }

    @PostMapping(value={"/stages", "/stages/{id}"}, consumes=MediaType.APPLICATION_JSON_VALUE)
    StageDetail saveStage(@PathVariable(required=false) String id, @Valid @RequestBody StageRequest form,
        Principal principal) {
        form.validateIntent(id);
        String owner = principal.getName();
        return stageDetail(owner, archive.saveStage(owner, id, form));
    }

    @PostMapping(value={"/entries", "/entries/{id}"}, consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    EntryDetail saveEntry(@PathVariable(required=false) String id, @Valid @ModelAttribute EntryRequest form,
        BindingResult errors, @RequestParam(required=false) List<MultipartFile> files, Principal principal) {
        ApiSupport.validate(errors);
        form.validateIntent(id);
        String owner = principal.getName();
        String saved = archive.saveEntry(owner, id, form, MultipartPhotoUpload.from(files));
        return entryDetail(owner, archive.entry(owner, saved, false));
    }

    @PostMapping(value="/stages/{id}/reflections", consumes=MediaType.APPLICATION_JSON_VALUE)
    StageDetail reflectStage(@PathVariable String id, @Valid @RequestBody ReflectionRequest form, Principal principal) {
        String owner = principal.getName();
        archive.reflect(owner, id, null, form.body(), form.submissionKey());
        return stageDetail(owner, id);
    }
    @PostMapping(value="/entries/{id}/reflections", consumes=MediaType.APPLICATION_JSON_VALUE)
    EntryDetail reflectEntry(@PathVariable String id, @Valid @RequestBody ReflectionRequest form, Principal principal) {
        String owner = principal.getName();
        archive.reflect(owner, null, id, form.body(), form.submissionKey());
        return entryDetail(owner, archive.entry(owner, id, false));
    }

    public record HighlightRequest(@NotNull @Min(0) Long version,@NotNull Boolean highlight) {}
    public record Highlight(String id,long version,boolean highlight) {}
    @PostMapping(value="/entries/{id}/highlight",consumes=MediaType.APPLICATION_JSON_VALUE)
    Highlight highlight(@PathVariable String id,@Valid @RequestBody HighlightRequest form,Principal principal){
        archive.setHighlight(principal.getName(),id,form.version(),form.highlight());
        return new Highlight(id,form.version()+1,form.highlight());
    }
    @PostMapping(value="/entries/{id}/trash", consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void trash(@PathVariable String id, @Valid @RequestBody VersionRequest form, Principal principal) {
        archive.changeTrash(principal.getName(), id, form.version(), true);
    }
    @PostMapping(value="/entries/{id}/restore", consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void restore(@PathVariable String id, @Valid @RequestBody VersionRequest form, Principal principal) {
        archive.changeTrash(principal.getName(), id, form.version(), false);
    }
    @PostMapping(value="/entries/{id}/photos/{photoId}/restore", consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void restorePhoto(@PathVariable String id,@PathVariable String photoId,@Valid @RequestBody VersionRequest form,Principal principal){archive.restorePhoto(principal.getName(),id,photoId,form.version());}
    @PostMapping(value="/entries/{id}/photos/{photoId}/remove", consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removePhoto(@PathVariable String id, @PathVariable String photoId, @Valid @RequestBody VersionRequest form,
        Principal principal) {
        archive.removePhoto(principal.getName(), id, photoId, form.version());
    }

    @GetMapping("/review") Review review(@RequestParam(required=false) Integer year, Principal principal) {
        var result = archive.annualReview(principal.getName(), year);
        return new Review(result.year(), result.years(), result.total(), result.highlights(),
            result.stageCount(), result.categoryCounts(), result.entries());
    }
    record Folio(@com.fasterxml.jackson.annotation.JsonUnwrapped Review summary,List<EntryDetail> details) {}
    @GetMapping(value="/review",params="include=folio")
    Folio folio(@RequestParam(required=false) Integer year, Principal principal){
        String owner=principal.getName();
        Review summary=review(year,principal);
        if(summary.total()==0)return new Folio(summary,List.of());
        Map<String,Entry> pages=new LinkedHashMap<>();
        archive.entries(owner,"",summary.year(),"","",false,false,0).stream().limit(6)
            .forEach(entry->pages.put(entry.id(),entry));
        summary.entries().stream().filter(entry->!pages.containsKey(entry.id())).limit(3)
            .forEach(entry->pages.put(entry.id(),entry));
        return new Folio(summary,details(owner,List.copyOf(pages.values()),false));
    }
    @PostMapping("/export") ResponseEntity<StreamingResponseBody> export(Principal principal) {
        String owner = principal.getName();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
            .header("Content-Disposition", "attachment; filename=jianzhang-archive.zip")
            .header("Cache-Control", "no-store").body(output -> exports.write(owner, output));
    }

    private StageDetail stageDetail(String owner, String id) {
        return new StageDetail(archive.stage(owner, id), archive.stageEntries(owner, id), archive.reflections(owner, id, null));
    }
    private EntryDetail entryDetail(String owner, Entry entry) {
        var details=archive.entryAssociations(owner,List.of(entry),false).get(entry.id());
        return new EntryDetail(entry,details.photos(),details.reflections(),details.removedPhotos());
    }
}
