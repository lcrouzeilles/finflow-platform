package com.finflow.transaction_service.service;

import org.springframework.stereotype.Component;

/**
 * Whether the outbox relay may publish on this run. Always open in
 * production; the failure lab can close it to show a relay that is down:
 * transfers keep committing, their events wait in the outbox, and nothing
 * is lost once it reopens.
 */
@Component
public class OutboxPublishGate {

    public boolean isOpen() {
        return true;
    }
}
