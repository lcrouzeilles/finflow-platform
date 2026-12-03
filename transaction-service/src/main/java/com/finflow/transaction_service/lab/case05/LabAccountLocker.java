package com.finflow.transaction_service.lab.case05;

import com.finflow.transaction_service.lab.LabBreakpoint;
import com.finflow.transaction_service.lab.LabBreakpoints;
import com.finflow.transaction_service.repository.AccountRepository;
import com.finflow.transaction_service.service.AccountLocker;

import java.util.UUID;

/**
 * With {@code transfer.unordered-locks} on, BROKEN: locks the source first
 * and then the destination, whatever their ids. A transfer A to B holds A
 * and waits for B while one B to A holds B and waits for A; PostgreSQL
 * detects the cycle after deadlock_timeout and aborts one of them.
 */
class LabAccountLocker extends AccountLocker {

    private final LabBreakpoints breakpoints;

    LabAccountLocker(LabBreakpoints breakpoints, AccountRepository accountRepository) {
        super(accountRepository);
        this.breakpoints = breakpoints;
    }

    @Override
    public LockedPair lockForTransfer(UUID sourceId, UUID destinationId) {
        if (!LabBreakpoint.ON.equals(breakpoints.value(Case05Lab.UNORDERED_LOCKS))) {
            return super.lockForTransfer(sourceId, destinationId);
        }
        var source = lock(sourceId);
        Case05Lab.pause(breakpoints);
        return new LockedPair(source, lock(destinationId));
    }
}
