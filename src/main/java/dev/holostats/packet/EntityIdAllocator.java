package dev.holostats.packet;

import java.util.concurrent.atomic.AtomicInteger;

public final class EntityIdAllocator {

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1_500_000_000);

    private EntityIdAllocator() {}

    public static int next() {
        int id = NEXT_ID.incrementAndGet();
        if (id > 2_000_000_000) {
            NEXT_ID.compareAndSet(id, 1_500_000_000);
            return NEXT_ID.incrementAndGet();
        }
        return id;
    }
}
