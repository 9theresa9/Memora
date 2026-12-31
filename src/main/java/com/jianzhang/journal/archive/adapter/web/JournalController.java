package com.jianzhang.journal.archive.adapter.web;

import com.jianzhang.journal.archive.application.ArchiveService;
import com.jianzhang.journal.media.application.PhotoTypes;

import java.security.Principal;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class JournalController {
    private final ArchiveService service;
    public JournalController(ArchiveService service){this.service=service;}

    @GetMapping("/healthz") String health(){return "ok";}

    @GetMapping("/media/{id}")
    ResponseEntity<byte[]> media(@PathVariable String id,
        @RequestParam(defaultValue="false") boolean thumbnail,
        @RequestParam(defaultValue="false") boolean download, Principal principal) {
        var photo=service.photo(principal.getName(),id,thumbnail);
        String disposition=download||PhotoTypes.heif(photo.contentType())?"attachment":"inline";
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(photo.contentType()))
            .header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff")
            .header("Content-Disposition",disposition+"; filename=photo"+PhotoTypes.extension(photo.contentType()))
            .body(photo.bytes());
    }
}
