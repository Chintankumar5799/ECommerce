package com.ecommerce.demo.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/chaos")
public class ChaosController {

    private static final Logger log = LoggerFactory.getLogger(ChaosController.class);

    // This static list will hold onto memory forever. The Garbage Collector CANNOT
    // clean this up
    // because it is attached to the class definition (a GC Root).
    List<byte[]> leakedMemory = new ArrayList<>();

    @GetMapping("/memory-leak")
    public ResponseEntity<String> triggerMemoryLeak() {
        // We moved the list INSIDE the method. It is no longer static!
        List<byte[]> temporaryMemory = new ArrayList<>();
        
        // Allocate 50 Megabytes of memory
        byte[] memoryBlock = new byte[50 * 1024 * 1024]; 
        temporaryMemory.add(memoryBlock);
        
        return ResponseEntity.ok("Successfully allocated 50MB temporarily. But because it's not static, the Garbage Collector will instantly delete it the millisecond this response is returned! Your server is safe!");
    }

    @GetMapping("/disk-full")
    public ResponseEntity<String> triggerDiskFull() {
        log.warn("Disk full simulation triggered! Writing massive amounts of data to log files...");
        
        // Generate a large string
        String garbageData = "CHAOS_LOG_DATA_PAYLOAD_".repeat(100);
        
        // Rapidly write 50,000 massive lines to the SLF4J logger to instantly inflate the log file size
        for (int i = 0; i < 50000; i++) {
            log.error("Simulated Error Line {}: {}", i, garbageData);
        }

        return ResponseEntity.ok("Successfully dumped hundreds of megabytes into your log file! If your log rotation isn't configured, your hard drive will eventually fill up!");
    }
}
