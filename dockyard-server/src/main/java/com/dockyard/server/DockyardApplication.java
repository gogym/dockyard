package com.dockyard.server;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;

@SpringBootApplication
@ComponentScan(basePackages = {"com.dockyard"})
@MapperScan(basePackages = "com.dockyard.server.module.**.repository")
public class DockyardApplication {

    public static void main(String[] args) {
        SpringApplication.run(DockyardApplication.class, args);
    }
}
