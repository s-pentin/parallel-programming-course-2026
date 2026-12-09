package lab3.stage2;

import lab3.Aggregator;
import lab3.Answer;
import lab3.Kit;
import lab3.PriceCall;
import lab3.PriceResult;
import lab3.Search;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Aggregator with one virtual thread per price key
 */
public class VirtualThreadAggregator implements Aggregator {

    private static final long CANCELLATION_RESERVE_NANOS = TimeUnit.MILLISECONDS.toNanos(5);
    private static final long PUBLICATION_GRACE_NANOS = TimeUnit.MILLISECONDS.toNanos(3);

    private final RoutePricing pricing;
    private final ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor();

    public VirtualThreadAggregator(Kit kit) {
        pricing = new RoutePricing(kit, CANCELLATION_RESERVE_NANOS,
                (key, searchId, cancelAt) -> awaitPrice(kit.client().getAsync(key, searchId), cancelAt));
    }

    @Override
    public CompletableFuture<Answer> search(Search search) {
        Batch batch = pricing.prepare(search);
        batch.tasks().forEach(requests::execute);
        return batch.answer();
    }

    static PriceResult awaitPrice(PriceCall call, long cancelAt) throws InterruptedException {
        var reply = call.future();
        try {
            try {
                return reply.get(cancelAt - System.nanoTime(), TimeUnit.NANOSECONDS);
            } catch (TimeoutException elapsed) {
                if (call.cancel()) {
                    return PriceResult.TIMEOUT;
                }
                return reply.get(cancelAt + PUBLICATION_GRACE_NANOS - System.nanoTime(), TimeUnit.NANOSECONDS);
            }
        } catch (TimeoutException elapsed) {
            return PriceResult.TIMEOUT;
        } catch (InterruptedException interrupted) {
            call.cancel();
            throw interrupted;
        } catch (ExecutionException failed) {
            throw new IllegalStateException(failed.getCause());
        }
    }

    @Override
    public void close() {
        requests.close();
    }
}
