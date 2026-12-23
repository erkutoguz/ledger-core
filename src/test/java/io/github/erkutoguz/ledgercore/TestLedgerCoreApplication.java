package io.github.erkutoguz.ledgercore;

import org.springframework.boot.SpringApplication;

public class TestLedgerCoreApplication {

    public static void main(String[] args) {
        SpringApplication.from(LedgerCoreApplication::main).run(args);
    }

}
