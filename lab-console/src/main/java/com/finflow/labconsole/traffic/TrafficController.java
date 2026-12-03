package com.finflow.labconsole.traffic;

import com.finflow.labconsole.client.GrafanaAnnotations;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/traffic")
public class TrafficController {

    private final TrafficGenerator traffic;
    private final GrafanaAnnotations annotations;

    public TrafficController(TrafficGenerator traffic, GrafanaAnnotations annotations) {
        this.traffic = traffic;
        this.annotations = annotations;
    }

    @GetMapping
    public TrafficGenerator.Status status() {
        return traffic.status();
    }

    /** {"running": true, "rate": 20} starts or adjusts; running=false stops. */
    @PostMapping
    public TrafficGenerator.Status control(@RequestBody Control control) {
        if (!control.running()) {
            annotations.annotate("Traffic stopped", "traffic");
            return traffic.stop();
        }
        TrafficGenerator.Status before = traffic.status();
        TrafficGenerator.Status after = traffic.start(control.rate() == null ? before.rate() : control.rate());
        if (before.state() != after.state() || before.rate() != after.rate()) {
            annotations.annotate("Traffic " + after.rate() + " req/s", "traffic");
        }
        return after;
    }

    public record Control(boolean running, Integer rate) {
    }
}
