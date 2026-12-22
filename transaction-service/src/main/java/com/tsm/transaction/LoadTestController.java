package com.tsm.transaction;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;

/** Publishes at a fixed rate. Used by scripts/load-test.sh. */
@RestController
class LoadTestController {

    private static final int CARDS = 100_000;

    private final TransactionPublisher publisher;

    LoadTestController(TransactionPublisher publisher) {
        this.publisher = publisher;
    }

    @PostMapping("/api/load-test")
    Map<String, Object> run(@RequestParam int tps, @RequestParam int seconds) {
        if (tps < 1 || tps > 20_000 || seconds < 1 || seconds > 300) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tps must be 1-20000 and seconds 1-300");
        }
        String run = "LOAD-" + UUID.randomUUID().toString().substring(0, 8);
        var random = new Random();
        var simulator = new TransactionSimulator(random);
        long total = (long) tps * seconds;
        long start = System.nanoTime();
        for (long i = 0; i < total; i++) {
            long due = start + i * 1_000_000_000L / tps;
            for (long wait = due - System.nanoTime(); wait > 0; wait = due - System.nanoTime()) {
                LockSupport.parkNanos(wait);
            }
            var card = new CardProfile(run + "-" + random.nextInt(CARDS), City.ISTANBUL, 300);
            publisher.publish(simulator.legitimate(card, Instant.now()).transaction());
        }
        publisher.flush();
        double elapsed = (System.nanoTime() - start) / 1e9;
        return Map.of("run", run, "sent", total, "achievedTps", Math.round(total / elapsed));
    }
}
