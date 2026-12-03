package com.finflow.transaction_service.ledger;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One movement of money: entries whose debits equal their credits.
 * {@link LedgerService#post} refuses an unbalanced journal.
 *
 * @param id       journal id; the ledger transaction's id when there is one
 * @param currency every entry's currency
 * @param entries  at least two
 */
public record Journal(UUID id, String currency, List<Entry> entries) {

    public enum Direction { DEBIT, CREDIT }

    /** A customer account ({@code accountId}) or a system account, never both. */
    public record Entry(UUID accountId, SystemAccount systemAccount, Direction direction, BigDecimal amount) {
    }

    public Journal {
        entries = List.copyOf(entries);
    }

    /** Money moves from one customer account to another. */
    public static Journal transfer(UUID id, UUID source, UUID destination, BigDecimal amount, String currency) {
        return new Journal(id, currency, List.of(
                new Entry(source, null, Direction.DEBIT, amount),
                new Entry(destination, null, Direction.CREDIT, amount)));
    }

    /** Money comes in from outside (a system account) to a customer account. */
    public static Journal inbound(UUID id, SystemAccount from, UUID destination, BigDecimal amount, String currency) {
        return new Journal(id, currency, List.of(
                new Entry(null, from, Direction.DEBIT, amount),
                new Entry(destination, null, Direction.CREDIT, amount)));
    }

    /** Money leaves a customer account to outside (a system account). */
    public static Journal outbound(UUID id, UUID source, SystemAccount to, BigDecimal amount, String currency) {
        return new Journal(id, currency, List.of(
                new Entry(source, null, Direction.DEBIT, amount),
                new Entry(null, to, Direction.CREDIT, amount)));
    }

    BigDecimal total(Direction direction) {
        return entries.stream()
                .filter(e -> e.direction() == direction)
                .map(Entry::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (id == null) {
            problems.add("journal id is required");
        }
        if (entries.size() < 2) {
            problems.add("a journal needs at least two entries");
        }
        for (Entry entry : entries) {
            if ((entry.accountId() == null) == (entry.systemAccount() == null)) {
                problems.add("each entry needs exactly one of account or system account");
            }
            if (entry.amount() == null || entry.amount().signum() <= 0) {
                problems.add("entry amounts must be positive");
            }
        }
        if (problems.isEmpty() && total(Direction.DEBIT).compareTo(total(Direction.CREDIT)) != 0) {
            problems.add("debits " + total(Direction.DEBIT) + " do not equal credits " + total(Direction.CREDIT));
        }
        return problems;
    }
}
