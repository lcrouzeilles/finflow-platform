package com.finflow.labconsole.scenario;

import com.finflow.labconsole.client.ApiCall;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The happy path every case starts from: two accounts, a deposit and a
 * transfer, and the balances that must result. Useful to check the stack
 * before an exercise, and as the baseline the broken variants deviate from.
 */
@Component
public class BasicTransferScenario implements Scenario {

    @Override
    public String id() {
        return "basic-transfer";
    }

    @Override
    public int labCase() {
        return 0;
    }

    @Override
    public String title() {
        return "Transferencia básica";
    }

    @Override
    public String description() {
        return "Crea dos cuentas, deposita 100 en la primera vía Stripe (depósito + webhook firmado) "
                + "y transfiere 30 a la segunda. Los saldos deben quedar en 70 y 30.";
    }

    @Override
    public void run(ScenarioContext context) {
        UUID source = context.fundedAccount(new BigDecimal("100.00"));
        UUID destination = context.fundedAccount(BigDecimal.ZERO);
        context.log("Cuentas %s (100) y %s (0)", source, destination);

        ApiCall transfer = context.api().transfer(source, destination, new BigDecimal("30.00"),
                "lab-basic-" + UUID.randomUUID());
        context.log("POST /transfers -> %s en %d ms", transfer.outcome(), transfer.millis());
        context.check("la transferencia se acepta", transfer.status() == 201, "status " + transfer.outcome());

        BigDecimal sourceBalance = context.api().balance(source);
        BigDecimal destinationBalance = context.api().balance(destination);
        context.check("origen queda en 70", sourceBalance != null && sourceBalance.compareTo(new BigDecimal("70")) == 0,
                "saldo " + sourceBalance);
        context.check("destino queda en 30",
                destinationBalance != null && destinationBalance.compareTo(new BigDecimal("30")) == 0,
                "saldo " + destinationBalance);
    }
}
