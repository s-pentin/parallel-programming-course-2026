import java.util.HashMap;
import java.util.Map;

final class StudentWorker {
    static int partition(String category, int partitions) {
        return Math.floorMod(category.hashCode(), partitions);
    }

    static void map(Broker.Chunk chunk, int partitions, int level, Broker broker) throws Exception {
        for (String row : chunk.rows()) {
            String[] fields = row.split(",", -1);
            String status = fields[3];
            if (!status.equals("PAID")) {
                continue;
            }

            String orderId = fields[0];
            String category = fields[1];
            long amount = Long.parseLong(fields[2]);
            int part = partition(category, partitions);
            broker.append(part, orderId, category, amount);
        }
        broker.ack(chunk.tag());
    }

    static void reduce(int partition, int level, Broker broker) throws Exception {
        Map<String, Long> totals = new HashMap<>();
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
                totals.merge(record.category(), record.value(), Long::sum);
                nextOffset = record.offset() + 1;
            }
            broker.commit(partition, nextOffset);
        }

        for (Map.Entry<String, Long> entry : totals.entrySet()) {
            if (entry.getValue() != 0) {
                broker.result(partition, entry.getKey(), entry.getValue());
            }
        }
    }

    static void main() {
//        System.out.println(Math.floorMod(-8, 3));
        System.out.println(Math.floorMod(-17, 7));
    }
}
