package com.jianzhang.journal.archive.adapter.web;

import com.jianzhang.journal.archive.application.MemoryService;
import com.jianzhang.journal.media.adapter.web.MultipartPhotoUpload;
import com.jianzhang.journal.media.application.PhotoSanitizer;
import com.jianzhang.journal.media.application.PhotoTypes;
import com.jianzhang.journal.shared.adapter.web.ApiSupport;

import static com.jianzhang.journal.archive.application.MemoryModels.*;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.List;
import org.springframework.http.*;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class MemoryController {
    private final MemoryService memory;
    public MemoryController(MemoryService memory) { this.memory=memory; }

    @GetMapping("/fragments")
    List<FragmentDetail> fragments(@RequestParam(defaultValue="false") boolean trash,Principal principal) {
        return memory.fragments(principal.getName(),trash);
    }
    @GetMapping("/fragments/page")
    FragmentPage page(@RequestParam(defaultValue="false") boolean trash,@RequestParam(defaultValue="0") int page,Principal principal) {
        return memory.fragmentPage(principal.getName(),trash,page);
    }
    @GetMapping("/fragments/changes")
    ResponseEntity<MemoryService.Changes> changes(@RequestParam(defaultValue="") String since,Principal principal) {
        var result=memory.changes(principal.getName(),since);
        return result==null?ResponseEntity.noContent().build():ResponseEntity.ok(result);
    }
    @GetMapping("/fragments/index")
    FragmentIndex index(@RequestParam(defaultValue="") String after,Principal principal) {
        return memory.fragmentIndex(principal.getName(),after);
    }
    @PostMapping(value="/fragments/batch",consumes=MediaType.APPLICATION_JSON_VALUE)
    List<FragmentDetail> batch(@Valid @RequestBody FragmentBatch form,Principal principal) {
        return memory.collect(principal.getName(),form.items());
    }
    @GetMapping("/fragments/{id}")
    FragmentDetail fragment(@PathVariable String id,@RequestParam(defaultValue="false") boolean trash,Principal principal) {
        return memory.fragmentDetail(principal.getName(),id,trash);
    }
    @PostMapping(value={"/fragments","/fragments/{id}"},consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    FragmentDetail saveFragment(@PathVariable(required=false) String id,@Valid @ModelAttribute FragmentRequest form,
        BindingResult errors,@RequestParam(required=false) List<MultipartFile> files,Principal principal) {
        ApiSupport.validate(errors);
        String owner=principal.getName(),saved=memory.saveFragment(owner,id,form,MultipartPhotoUpload.from(files));
        return memory.fragmentDetail(owner,saved,true);
    }
    @PostMapping(value="/fragments/{id}/convert",consumes=MediaType.APPLICATION_JSON_VALUE)
    FragmentDetail convert(@PathVariable String id,@Valid @RequestBody ConversionRequest form,Principal principal) {
        String owner=principal.getName();memory.convert(owner,id,form);return memory.fragmentDetail(owner,id,true);
    }
    @PostMapping(value="/fragments/{id}/trash",consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void trash(@PathVariable String id,@Valid @RequestBody ApiController.VersionRequest form,Principal principal) {
        memory.changeTrash(principal.getName(),id,form.version(),true);
    }
    @PostMapping(value="/fragments/{id}/restore",consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void restore(@PathVariable String id,@Valid @RequestBody ApiController.VersionRequest form,Principal principal) {
        memory.changeTrash(principal.getName(),id,form.version(),false);
    }
    @PostMapping(value="/fragments/{id}/photos/{photoId}/restore",consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void restorePhoto(@PathVariable String id,@PathVariable String photoId,@Valid @RequestBody ApiController.VersionRequest form,Principal principal){memory.restorePhoto(principal.getName(),id,photoId,form.version());}
    @PostMapping(value="/fragments/{id}/photos/{photoId}/remove",consumes=MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removePhoto(@PathVariable String id,@PathVariable String photoId,@Valid @RequestBody ApiController.VersionRequest form,Principal principal) {
        memory.removePhoto(principal.getName(),id,photoId,form.version());
    }
    @GetMapping("/fragments/photos/{photoId}")
    ResponseEntity<byte[]> photo(@PathVariable String photoId,@RequestParam(defaultValue="false") boolean thumbnail,@RequestParam(defaultValue="false") boolean download,Principal principal) {
        PhotoSanitizer.CleanPhoto photo=memory.photo(principal.getName(),photoId,thumbnail);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(photo.contentType()))
            .header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff").header("Content-Disposition",(download||PhotoTypes.heif(photo.contentType())?"attachment":"inline")+"; filename=photo"+PhotoTypes.extension(photo.contentType())).body(photo.bytes());
    }
    @GetMapping("/topics") List<Topic> topics(Principal principal) { return memory.topics(principal.getName()); }
    @GetMapping("/topics/{id}") TopicDetail topic(@PathVariable String id,Principal principal) { return memory.topicDetail(principal.getName(),id); }
    @PostMapping(value={"/topics","/topics/{id}"},consumes=MediaType.APPLICATION_JSON_VALUE)
    TopicDetail saveTopic(@PathVariable(required=false) String id,@Valid @RequestBody TopicRequest form,Principal principal) {
        String owner=principal.getName();return memory.topicDetail(owner,memory.saveTopic(owner,id,form));
    }
}
