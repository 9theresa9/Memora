package com.jianzhang.journal.draft;

import com.jianzhang.journal.shared.ArchiveProblem;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/drafts")
public class DraftController {
    private final DraftService drafts;
    public DraftController(DraftService drafts){this.drafts=drafts;}
    @GetMapping List<DraftModels.Summary> list(@RequestParam(defaultValue="") String kind,Principal principal){
        if(!kind.isEmpty()&&!kind.equals("recall"))throw invalid();
        return drafts.list(principal.getName(),kind.equals("recall"));
    }
    @GetMapping("/{id}") DraftModels.Detail detail(@PathVariable String id,Principal principal){return drafts.detail(principal.getName(),id);}
    @PostMapping(value="/{id}",consumes=MediaType.APPLICATION_JSON_VALUE)
    DraftModels.Detail save(@PathVariable String id,HttpServletRequest request,Principal principal)throws IOException {
        DraftPayload.Save save;
        try{save=DraftPayload.parse(body(request));}catch(IllegalArgumentException e){throw invalid();}
        return drafts.save(principal.getName(),id,save);
    }
    @PostMapping(value="/{id}/recover",consumes=MediaType.APPLICATION_JSON_VALUE)
    DraftModels.Detail recover(@PathVariable String id,HttpServletRequest request,Principal principal)throws IOException {
        return drafts.recover(principal.getName(),id,revision(request));
    }
    @PostMapping(value="/{id}/discard",consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void discard(@PathVariable String id,HttpServletRequest request,Principal principal)throws IOException {
        drafts.discard(principal.getName(),id,revision(request));
    }
    private long revision(HttpServletRequest request)throws IOException {
        try{return DraftPayload.revision(body(request));}catch(IllegalArgumentException e){throw invalid();}
    }
    private byte[] body(HttpServletRequest request)throws IOException {
        if(request.getContentLengthLong()>DraftPayload.MAX_BYTES)throw large();
        byte[] bytes=request.getInputStream().readNBytes(DraftPayload.MAX_BYTES+1);
        if(bytes.length>DraftPayload.MAX_BYTES)throw large();return bytes;
    }
    private static ArchiveProblem invalid(){return new ArchiveProblem(400,"草稿格式无效。只能保存指定编辑器的文字、日期与记录引用，不接受照片或账号信息。");}
    private static ArchiveProblem large(){return new ArchiveProblem(413,"草稿内容过大，请缩短文字后重试。");}
}
