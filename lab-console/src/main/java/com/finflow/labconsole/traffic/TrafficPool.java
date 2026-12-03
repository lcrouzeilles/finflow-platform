package com.finflow.labconsole.traffic;

import com.finflow.labconsole.client.ApiCall;
import com.finflow.labconsole.client.FinflowApiClient;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The funded accounts background traffic works on. The first two are "hot":
 * half the transfers go between them, so they contend for the same row
 * locks the way a popular merchant account does.
 */
public class TrafficPool {

    public static final int SIZE = 8;
    static final BigDecimal INITIAL_BALANCE = new BigDecimal("10000.00");

    private final FinflowApiClient api;
    private final List<UUID> accounts;

    private TrafficPool(FinflowApiClient api, List<UUID> accounts) {
        this.api = api;
        this.accounts = List.copyOf(accounts);
    }

    /** Creates and funds the accounts through the real API. */
    public static TrafficPool prepare(FinflowApiClient api) {
        List<UUID> accounts = new ArrayList<>();
        for (int i = 0; i < SIZE; i++) {
            ApiCall created = api.createAccount();
            if (!created.is2xx()) {
                throw new IllegalStateException("Could not create a traffic account: " + created.outcome()
                        + " " + created.body());
            }
            UUID id = UUID.fromString(created.text("id"));
            ApiCall funded = api.fund(id, INITIAL_BALANCE);
            if (!funded.is2xx()) {
                throw new IllegalStateException("Could not fund a traffic account: " + funded.outcome()
                        + " " + funded.body());
            }
            accounts.add(id);
        }
        return new TrafficPool(api, accounts);
    }

    public FinflowApiClient api() {
        return api;
    }

    public List<UUID> accounts() {
        return accounts;
    }

    public UUID any() {
        return accounts.get(ThreadLocalRandom.current().nextInt(accounts.size()));
    }

    /** Two different accounts; half the time the two hot ones. */
    public UUID[] pair() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (random.nextBoolean()) {
            return random.nextBoolean()
                    ? new UUID[]{accounts.get(0), accounts.get(1)}
                    : new UUID[]{accounts.get(1), accounts.get(0)};
        }
        UUID source = any();
        UUID destination = any();
        while (destination.equals(source)) {
            destination = any();
        }
        return new UUID[]{source, destination};
    }

    public static BigDecimal smallAmount() {
        return BigDecimal.valueOf(ThreadLocalRandom.current().nextInt(100, 2000), 2);
    }
}
