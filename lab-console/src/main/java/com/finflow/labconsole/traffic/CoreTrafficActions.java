package com.finflow.labconsole.traffic;

import com.finflow.labconsole.client.ApiCall;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;
import java.util.function.Function;

/** Transfers, balance reads and deposits: the flows that exist from the start. */
@Configuration
public class CoreTrafficActions {

    @Bean
    TrafficAction transferAction() {
        return action("transfer", 6, pool -> {
            UUID[] pair = pool.pair();
            return pool.api().transfer(pair[0], pair[1], TrafficPool.smallAmount(), "lab-xfer-" + UUID.randomUUID());
        });
    }

    @Bean
    TrafficAction readAccountAction() {
        return action("read-account", 3, pool -> pool.api().account(pool.any()));
    }

    @Bean
    TrafficAction depositAction() {
        return action("deposit", 1, pool -> pool.api().fund(pool.any(), TrafficPool.smallAmount()));
    }

    /** Builds a {@link TrafficAction} from a name, a weight and a call. */
    public static TrafficAction action(String name, int weight, Function<TrafficPool, ApiCall> call) {
        return new TrafficAction() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public int weight() {
                return weight;
            }

            @Override
            public ApiCall run(TrafficPool pool) {
                return call.apply(pool);
            }
        };
    }
}
