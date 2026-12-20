package com.amway.lottery;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SpinTheWheelApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpinTheWheelApplication.class, args);
    }
}
