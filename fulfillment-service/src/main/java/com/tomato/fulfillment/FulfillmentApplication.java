package com.tomato.fulfillment;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication(scanBasePackages={"com.tomato.common","com.tomato.fulfillment"})
@EnableScheduling
public class FulfillmentApplication { public static void main(String[] args) { SpringApplication.run(FulfillmentApplication.class,args); } }
