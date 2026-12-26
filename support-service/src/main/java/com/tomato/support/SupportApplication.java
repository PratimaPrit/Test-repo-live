package com.tomato.support;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication(scanBasePackages={"com.tomato.common","com.tomato.support"})
@EnableScheduling
public class SupportApplication { public static void main(String[] args) { SpringApplication.run(SupportApplication.class,args); } }
