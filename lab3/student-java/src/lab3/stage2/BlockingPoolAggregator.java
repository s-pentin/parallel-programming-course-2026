package lab3.stage2;

import lab3.Aggregator;
import lab3.Answer;
import lab3.Kit;
import lab3.Search;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class BlockingPoolAggregator implements Aggregator {
    private static final int DEFAULT_POOL_SIZE = 200;

    private final RoutePricing pricing;
    private final ThreadPoolExecutor workers;
    private final ScheduledThreadPoolExecutor deadlines;

    public BlockingPoolAggregator(Kit kit) {
        int poolSize = kit.intOption("pool", DEFAULT_POOL_SIZE);
        if (poolSize <= 0) {
            throw new IllegalArgumentException("pool size must be positive");
        }
        pricing = new RoutePricing(kit);
        workers = new ThreadPoolExecutor(poolSize, poolSize, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), Thread.ofPlatform().name("price-worker-", 0).factory());
        deadlines = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().name("price-deadlines").factory());
        deadlines.setRemoveOnCancelPolicy(true);
    }

    @Override
    public CompletableFuture<Answer> search(Search search) {
        Batch batch = pricing.prepare(search);
        batch.tasks().forEach(workers::execute);

        long delay = batch.requestDeadline() - System.nanoTime();
        var expiry = deadlines.schedule(() -> expireQueuedTasks(batch), delay, TimeUnit.NANOSECONDS);
        return batch.answer().whenComplete((answer, error) -> expiry.cancel(false));
    }

    private void expireQueuedTasks(Batch batch) {
        for (PriceTask task : batch.tasks()) {
            if (workers.remove(task)) {
                task.expire();
            }
        }
    }

    @Override
    public void close() {
        try {
            workers.close();
        } finally {
            deadlines.close();
        }
    }
}
