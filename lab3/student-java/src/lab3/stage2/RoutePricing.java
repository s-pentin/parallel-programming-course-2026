package lab3.stage2;

import lab3.Answer;
import lab3.Flight;
import lab3.Kit;
import lab3.PriceKey;
import lab3.PriceResult;
import lab3.Search;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

final class RoutePricing {

    private static final int MAX_ATTEMPTS = 3;
    private static final long BLOCKING_RESERVE_NANOS = TimeUnit.MILLISECONDS.toNanos(15);

    private final Kit kit;
    private final long answerReserveNanos;
    private final PriceRequest priceRequest;
    private final Map<String, Semaphore> airlineSlots = new ConcurrentHashMap<>();

    RoutePricing(Kit kit) {
        this(kit, BLOCKING_RESERVE_NANOS,
                (key, searchId, deadline)
                        -> kit.client().get(key, searchId, Duration.ofNanos(deadline - System.nanoTime()))
        );
    }

    RoutePricing(Kit kit, long answerReserveNanos, PriceRequest priceRequest) {
        this.kit = kit;
        this.answerReserveNanos = answerReserveNanos;
        this.priceRequest = priceRequest;
    }

    Batch prepare(Search search) {
        long requestDeadline = search.deadlineNanos() - answerReserveNanos;
        Map<PriceKey, PriceTask> tasks = new LinkedHashMap<>();
        for (Search.Route route : search.routes()) {
            for (Flight flight : route.flights()) {
                tasks.computeIfAbsent(flight.priceKey(), key -> new PriceTask(this, search.id(), key, requestDeadline));
            }
        }

        var completions = tasks.values().stream()
                .map(PriceTask::result)
                .toArray(CompletableFuture<?>[]::new);
        var answer = CompletableFuture.allOf(completions).thenApply(ignored -> buildAnswer(search, tasks));
        return new Batch(requestDeadline, List.copyOf(tasks.values()), answer);
    }

    PriceResult requestPrice(long searchId, PriceKey key, long deadline) {
        Semaphore slots = airlineSlots.computeIfAbsent(key.airline(), airline -> new Semaphore(kit.limit(airline), true));
        long remaining = deadline - System.nanoTime();
        try {
            if (remaining <= 0 || !slots.tryAcquire(remaining, TimeUnit.NANOSECONDS)) {
                return PriceResult.TIMEOUT;
            }
            try {
                for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
                    remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        return PriceResult.TIMEOUT;
                    }
                    PriceResult price = priceRequest.get(key, searchId, deadline);
                    if (price.kind() != PriceResult.Kind.ERR) {
                        return price;
                    }
                }
                return PriceResult.ERR;
            } finally {
                slots.release();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PriceResult.TIMEOUT;
        }
    }

    private static Answer buildAnswer(Search search, Map<PriceKey, PriceTask> tasks) {
        List<Answer.RouteResult> results = new ArrayList<>(search.routes().size());
        for (Search.Route route : search.routes()) {
            results.add(priceRoute(route, tasks));
        }
        return Answer.of(search, results);
    }

    private static Answer.RouteResult priceRoute(Search.Route route, Map<PriceKey, PriceTask> tasks) {
        int total = 0;
        boolean missingPrice = false;
        for (Flight flight : route.flights()) {
            PriceResult result = tasks.get(flight.priceKey()).result().join();
            if (!result.ok()) {
                missingPrice = true;
                continue;
            }
            int price = result.priceOf(flight.id());
            if (price < 0) {
                return Answer.RouteResult.NO_SEATS;
            }
            total += price;
        }
        return missingPrice ? Answer.RouteResult.UNPRICED : Answer.RouteResult.priced(total);
    }
}
