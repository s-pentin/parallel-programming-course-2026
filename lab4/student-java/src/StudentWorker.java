import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class StudentWorker {
    static int partition(String category, int partitions) {
        return Math.floorMod(category.hashCode(), partitions);
    }

    static void map(Broker.Chunk chunk, int partitions, int level, Broker broker) throws Exception {
        Map<String, Long> chunkTotals = new HashMap<>();

        for (String row : chunk.rows()) {
            Order order = parse(row);
            if (order == null) {
                broker.dlq(row);
                continue;
            }
            if (!order.status().equals("PAID")) {
                continue;
            }

            String category = order.category();
            if (level == 1) {
                broker.append(partition(category, partitions), order.id(), category, order.amount());
            } else {
                chunkTotals.merge(category, order.amount(), Long::sum);
            }
        }

        for (Map.Entry<String, Long> entry : chunkTotals.entrySet()) {
            String category = entry.getKey();
            String key = chunk.id() + ":" + category;
            broker.append(partition(category, partitions), key, category, entry.getValue());
        }
        broker.ack(chunk.tag());
    }

    static void reduce(int partition, int level, Broker broker) throws Exception {
        Map<String, Long> totals = new HashMap<>();
        Set<String> seenKeys = new HashSet<>();
        int nextOffset = broker.offset(partition);

        while (true) {
            Broker.Batch batch = broker.read(partition, nextOffset, 64);
            if (batch.state() == Broker.State.EOF) {
                break;
            }
            if (batch.state() == Broker.State.WAIT) {
                Thread.sleep(5);
                continue;
            }

            for (Broker.Record record : batch.records()) {
                if (level != 4 || seenKeys.add(record.key())) {
                    totals.merge(record.category(), record.value(), Long::sum);
                }
                nextOffset = record.offset() + 1; // Дубль тоже занимает позицию в журнале
            }
            broker.commit(partition, nextOffset);
        }

        for (Map.Entry<String, Long> entry : totals.entrySet()) {
            if (entry.getValue() != 0) {
                broker.result(partition, entry.getKey(), entry.getValue());
            }
        }
    }

    private record Order(String id, String category, long amount, String status) {
    }

    private static Order parse(String row) {
        String[] fields = row.split(",", -1);
        if (fields.length != 4) {
            return null;
        }

        String orderId = fields[0];
        String category = fields[1];
        String amount = fields[2];
        String status = fields[3];
        if (orderId.isBlank() || category.isBlank() || !isValidStatus(status) || !isDigits(amount)) {
            return null;
        }

        try {
            return new Order(orderId, category, Long.parseLong(amount), status);
        } catch (NumberFormatException overflow) {
            return null;
        }
    }

    private static boolean isValidStatus(String status) {
        return status.equals("PAID") || status.equals("PENDING") || status.equals("CANCELLED");
    }

    private static boolean isDigits(String amount) {
        if (amount.isEmpty()) {
            return false;
        }
        for (int i = 0; i < amount.length(); i++) {
            char digit = amount.charAt(i);
            if (digit < '0' || digit > '9') {
                return false;
            }
        }
        return true;
    }
}
