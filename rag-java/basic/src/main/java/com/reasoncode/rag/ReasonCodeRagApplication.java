package com.reasoncode.rag;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ReasonCodeRagApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReasonCodeRagApplication.class, args);
    }
}
