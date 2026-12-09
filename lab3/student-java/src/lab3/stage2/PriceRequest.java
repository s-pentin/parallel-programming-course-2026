package lab3.stage2;

import lab3.PriceKey;
import lab3.PriceResult;

@FunctionalInterface
interface PriceRequest {

    PriceResult get(PriceKey key, long searchId, long deadline) throws InterruptedException;
}
