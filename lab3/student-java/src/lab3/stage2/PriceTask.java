package lab3.stage2;

import lab3.PriceKey;
import lab3.PriceResult;

import java.util.concurrent.CompletableFuture;

final class PriceTask implements Runnable {

    private final RoutePricing pricing;
    private final long searchId;
    private final PriceKey key;
    private final long deadline;
    private final CompletableFuture<PriceResult> result = new CompletableFuture<>();

    PriceTask(RoutePricing pricing, long searchId, PriceKey key, long deadline) {
        this.pricing = pricing;
        this.searchId = searchId;
        this.key = key;
        this.deadline = deadline;
    }

    CompletableFuture<PriceResult> result() {
        return result;
    }

    @Override
    public void run() {
        try {
            result.complete(pricing.requestPrice(searchId, key, deadline));
        } catch (RuntimeException | Error error) {
            result.completeExceptionally(error);
        }
    }

    void expire() {
        result.complete(PriceResult.TIMEOUT);
    }
}
