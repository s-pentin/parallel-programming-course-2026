package lab3.stage2;

import lab3.Answer;

import java.util.List;
import java.util.concurrent.CompletableFuture;

record Batch(long requestDeadline, List<PriceTask> tasks, CompletableFuture<Answer> answer) {
}
