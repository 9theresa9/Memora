package com.jianzhang.journal.backup;

import java.security.Principal;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/backups")
public class BackupController {
    private final BackupService backups;
    public BackupController(BackupService backups){this.backups=backups;}
    @GetMapping("/status") ResponseEntity<?> status(Principal principal) {
        return ResponseEntity.ok().header("Cache-Control","no-store").body(Map.of(
            "systemBackup",Map.of("status","UNCONFIGURED","verification","UNVERIFIED","scheduled",false,"offsite",false),
            "photoBytes",backups.photoBytes(principal.getName()),
            "contentExport",Map.of("kind","OWNER_CONTENT_EXPORT","includesCredentials",false,"restorable",false)));
    }
    @GetMapping("/history") ResponseEntity<BackupService.History> history(Principal principal,@RequestParam(defaultValue="0") int page) {
        return ResponseEntity.ok().header("Cache-Control","no-store").body(backups.history(principal.getName(),page));
    }
}
