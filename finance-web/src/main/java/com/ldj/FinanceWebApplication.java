package com.ldj;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.server.servlet.context.ServletComponentScan;
import org.springframework.scheduling.annotation.EnableAsync;

@EnableAsync
@ServletComponentScan
@SpringBootApplication
public class FinanceWebApplication {

    public static void main(String[] args) {
        SpringApplication.run(FinanceWebApplication.class, args);
    }

}
