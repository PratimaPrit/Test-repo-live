package com.tomato.location;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication(scanBasePackages={"com.tomato.common","com.tomato.location"})
@EnableScheduling
public class LocationApplication { public static void main(String[] args) { SpringApplication.run(LocationApplication.class,args); } }
