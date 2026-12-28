package com.jianzhang.journal;

import static com.jianzhang.journal.archive.domain.ArchiveModels.*;
import static com.jianzhang.journal.Forms.*;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.servlet.view.RedirectView;

@Controller
public class JournalController {
    private final ArchiveService service;private final ExportService exports;
    public JournalController(ArchiveService service,ExportService exports){this.service=service;this.exports=exports;}
    @ModelAttribute void common(Model model,Principal p){model.addAttribute("categories",CATEGORIES);model.addAttribute("precisions",PRECISIONS);model.addAttribute("username",p==null?"":p.getName());model.addAttribute("stages",p==null?List.of():service.stages(p.getName()));}
    @GetMapping(value="/login",params="basic") String basicLogin(){return "login";}
    @GetMapping(value="/login",params="!basic") RedirectView login(HttpServletRequest request){
        // The single public entrance is the Vue book cover; POST /login remains Spring Security.
        String target="/app/";
        if(request.getParameterMap().containsKey("error"))target+="?login=error";
        else if(request.getParameterMap().containsKey("logout"))target+="?login=logout";
        RedirectView redirect=new RedirectView(target,true);
        redirect.setExposeModelAttributes(false);
        return redirect;
    }
    @GetMapping("/healthz") @ResponseBody String health(){return "ok";}
    @GetMapping("/") String home(Principal p,Model m,@ModelAttribute("stages") List<Stage> stages){
        String owner=p.getName();
        Stage cover=stages.stream().filter(Stage::ongoing).reduce((previous,current)->current)
            .orElse(stages.isEmpty()?null:stages.getLast());
        m.addAttribute("coverStage",cover);m.addAttribute("coverIndex",cover==null?0:stages.indexOf(cover)+1);
        m.addAttribute("recentEntries",service.entries(owner,null,null,null,null,false,false,0).stream().limit(3).toList());
        m.addAttribute("latestReflection",service.latestReflection(owner).orElse(null));return "home";
    }
    @GetMapping("/stages/new") String newStage(Model m){return stageForm(m,new StageForm(),null);}
    @GetMapping("/stages/{id}/edit") String editStage(@PathVariable String id,Principal p,Model m){Stage s=service.stage(p.getName(),id);StageForm f=new StageForm();f.setTitle(s.title());f.setSummary(s.summary());f.setStartYear(s.startYear());f.setEndYear(s.endYear());f.setOngoing(s.ongoing());f.setVersion(s.version());return stageForm(m,f,id);}
    private String stageForm(Model m,StageForm f,String id){m.addAttribute("form",f);m.addAttribute("action",id==null?"/stages":"/stages/"+id);m.addAttribute("heading",id==null?"为人生写一个章节":"重新整理这个阶段");return "stage-form";}
    @PostMapping({"/stages","/stages/{id}"}) String saveStage(@PathVariable(required=false) String id,@Valid @ModelAttribute("form") StageForm f,BindingResult errors,Principal p,Model m,HttpServletResponse response,RedirectAttributes flash){
        if(errors.hasErrors()){response.setStatus(400);m.addAttribute("error","请检查标题、年份与文字长度。你的内容仍在这里。");return stageForm(m,f,id);}
        try{String saved=service.saveStage(p.getName(),id,f);flash.addFlashAttribute("notice","这个人生阶段已经保存。");return "redirect:/stages/"+saved;}catch(ArchiveProblem problem){response.setStatus(problem.status());m.addAttribute("error",problem.getMessage());return stageForm(m,f,id);}
    }
    @GetMapping("/stages/{id}") String stage(@PathVariable String id,Principal p,Model m){return stagePage(p.getName(),id,m);}
    private String stagePage(String owner,String id,Model m){m.addAttribute("stage",service.stage(owner,id));m.addAttribute("entries",service.stageEntries(owner,id));m.addAttribute("reflections",service.reflections(owner,id,null));if(!m.containsAttribute("reflectionKey"))m.addAttribute("reflectionKey",UUID.randomUUID().toString());if(!m.containsAttribute("reflectionBody"))m.addAttribute("reflectionBody","");return "stage";}
    @GetMapping({"/entries","/trash"}) String timeline(Principal p,Model m,@RequestParam(defaultValue="") String q,@RequestParam(required=false) Integer year,@RequestParam(defaultValue="") String category,@RequestParam(defaultValue="") String stageId,@RequestParam(defaultValue="false") boolean highlight,@RequestParam(defaultValue="0") int page,jakarta.servlet.http.HttpServletRequest req){
        boolean trash=req.getRequestURI().endsWith("/trash");page=Math.max(0,Math.min(page,100000));List<Entry> rows=service.entries(p.getName(),q,year,category,stageId,highlight,trash,page);m.addAttribute("entries",rows.stream().limit(20).toList());m.addAttribute("page",page);m.addAttribute("hasNext",rows.size()>20);m.addAttribute("filterQ",q);m.addAttribute("filterYear",year);m.addAttribute("filterCategory",category);m.addAttribute("filterStageId",stageId);m.addAttribute("filterHighlight",highlight);m.addAttribute("trash",trash);return "timeline";
    }
    @GetMapping("/entries/new") String newEntry(@RequestParam(required=false) String stageId,Principal p,Model m){EntryForm f=new EntryForm();f.setOccurredOn(LocalDate.now());if(stageId!=null){service.stage(p.getName(),stageId);f.setStageId(stageId);}return entryForm(p.getName(),m,f,null);}
    @GetMapping("/entries/{id}/edit") String editEntry(@PathVariable String id,Principal p,Model m){Entry e=service.entry(p.getName(),id,false);EntryForm f=new EntryForm();f.setStageId(e.stageId());f.setTitle(e.title());f.setBody(e.body());f.setFeelings(e.feelings());f.setOccurredOn(e.occurredOn());f.setPrecision(e.precision());f.setCategory(e.category());f.setMood(e.mood());f.setPlace(e.place());f.setTags(e.tags());f.setHighlight(e.highlight());f.setVersion(e.version());return entryForm(p.getName(),m,f,id);}
    private String entryForm(String owner,Model m,EntryForm f,String id){m.addAttribute("form",f);m.addAttribute("action",id==null?"/entries":"/entries/"+id);m.addAttribute("heading",id==null?"留下一段人生经历":"整理这段经历");m.addAttribute("photos",id==null?List.of():service.photos(owner,id));return "entry-form";}
    @PostMapping({"/entries","/entries/{id}"}) String saveEntry(@PathVariable(required=false) String id,@Valid @ModelAttribute("form") EntryForm f,BindingResult errors,@RequestParam(required=false) List<MultipartFile> files,Principal p,Model m,HttpServletResponse response,RedirectAttributes flash){
        if(errors.hasErrors()){response.setStatus(400);m.addAttribute("error","请检查内容、日期与文字长度。已选照片需要重新选择。");return entryForm(p.getName(),m,f,id);}
        try{String saved=service.saveEntry(p.getName(),id,f,files);flash.addFlashAttribute("notice","经历已保存，随时可以回来续写感悟。");return "redirect:/entries/"+saved;}catch(ArchiveProblem problem){if(problem.status()==404)throw problem;response.setStatus(problem.status());m.addAttribute("error",problem.getMessage()+" 已选照片需要重新选择。");return entryForm(p.getName(),m,f,id);}
    }
    @GetMapping("/entries/{id}") String entry(@PathVariable String id,Principal p,Model m){return entryPage(p.getName(),id,m);}
    private String entryPage(String owner,String id,Model m){m.addAttribute("entry",service.entry(owner,id,false));m.addAttribute("photos",service.photos(owner,id));m.addAttribute("removedPhotos",service.removedPhotos(owner,id));m.addAttribute("reflections",service.reflections(owner,null,id));if(!m.containsAttribute("reflectionKey"))m.addAttribute("reflectionKey",UUID.randomUUID().toString());if(!m.containsAttribute("reflectionBody"))m.addAttribute("reflectionBody","");return "entry";}
    @PostMapping({"/stages/{id}/reflections","/entries/{id}/reflections"}) String reflect(@PathVariable String id,@RequestParam String body,@RequestParam String submissionKey,Principal p,Model m,jakarta.servlet.http.HttpServletRequest req,HttpServletResponse response,RedirectAttributes flash){
        boolean stage=req.getRequestURI().startsWith("/stages/");try{service.reflect(p.getName(),stage?id:null,stage?null:id,body,submissionKey);flash.addFlashAttribute("notice","这次感悟已留下，之前的想法仍然保留。");return "redirect:"+(stage?"/stages/":"/entries/")+id;}catch(ArchiveProblem problem){if(problem.status()==404)throw problem;response.setStatus(problem.status());m.addAttribute("error",problem.getMessage());m.addAttribute("reflectionBody",body);m.addAttribute("reflectionKey",submissionKey);return stage?stagePage(p.getName(),id,m):entryPage(p.getName(),id,m);}
    }
    @GetMapping("/entries/{id}/trash") String confirmTrash(@PathVariable String id,Principal p,Model m){m.addAttribute("entry",service.entry(p.getName(),id,false));return "confirm-trash";}
    @PostMapping("/entries/{id}/trash") String trash(@PathVariable String id,@RequestParam long version,Principal p,RedirectAttributes flash){service.changeTrash(p.getName(),id,version,true);flash.addFlashAttribute("notice","已移入回收站，可以随时恢复。");return "redirect:/entries";}
    @PostMapping("/entries/{id}/restore") String restore(@PathVariable String id,@RequestParam long version,Principal p,RedirectAttributes flash){service.changeTrash(p.getName(),id,version,false);flash.addFlashAttribute("notice","这段经历已经恢复。");return "redirect:/entries/"+id;}
    @PostMapping("/entries/{id}/photos/{photoId}/restore") String restorePhoto(@PathVariable String id,@PathVariable String photoId,@RequestParam long version,Principal p,RedirectAttributes flash){service.restorePhoto(p.getName(),id,photoId,version);flash.addFlashAttribute("notice","照片已经恢复。");return "redirect:/entries/"+id;}
    @PostMapping("/entries/{id}/photos/{photoId}/remove") String removePhoto(@PathVariable String id,@PathVariable String photoId,@RequestParam long version,Principal p,RedirectAttributes flash){service.removePhoto(p.getName(),id,photoId,version);flash.addFlashAttribute("notice","照片已移除。");return "redirect:/entries/"+id;}
    @GetMapping("/media/{id}") ResponseEntity<byte[]> media(@PathVariable String id,@RequestParam(defaultValue="false") boolean thumbnail,@RequestParam(defaultValue="false") boolean download,Principal p){PhotoSanitizer.CleanPhoto photo=service.photo(p.getName(),id,thumbnail);return ResponseEntity.ok().contentType(MediaType.parseMediaType(photo.contentType())).header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff").header("Content-Disposition",(download||PhotoTypes.heif(photo.contentType())?"attachment":"inline")+"; filename=photo"+PhotoTypes.extension(photo.contentType())).body(photo.bytes());}
    @GetMapping("/review") String review(@RequestParam(required=false) Integer year,Principal p,Model m){
        var result=service.annualReview(p.getName(),year);
        m.addAttribute("year",result.year());m.addAttribute("years",result.years());
        m.addAttribute("total",result.total());m.addAttribute("highlights",result.highlights());
        m.addAttribute("stageCount",result.stageCount());m.addAttribute("categoryCounts",result.categoryCounts());
        m.addAttribute("entries",result.entries());return "review";
    }
    @GetMapping("/settings") String settings(){return "settings";}
    @PostMapping("/export") ResponseEntity<StreamingResponseBody> export(Principal p){String owner=p.getName();return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip")).header("Content-Disposition","attachment; filename=jianzhang-archive.zip").header("Cache-Control","no-store").body(out->exports.write(owner,out));}
}
