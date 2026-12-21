package com.mgdaas.whartonto;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@MapperScan({
        "com.mgdaas.whartonto.action.mapper",
        "com.mgdaas.whartonto.analysis.mapper",
        "com.mgdaas.whartonto.audit.mapper",
        "com.mgdaas.whartonto.ai.mapper",
        "com.mgdaas.whartonto.ai.harness.mapper",
        "com.mgdaas.whartonto.authz.mapper",
        "com.mgdaas.whartonto.authz.outbox",
        "com.mgdaas.whartonto.identity.mapper",
        "com.mgdaas.whartonto.integration.mapper",
        "com.mgdaas.whartonto.ontology.mapper",
        "com.mgdaas.whartonto.project.mapper",
        "com.mgdaas.whartonto.runtime.mapper",
        "com.mgdaas.whartonto.system.mapper"
})
@ConfigurationPropertiesScan("com.mgdaas.whartonto")
@SpringBootApplication
public class WhartOntoApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(WhartOntoApiApplication.class, args);
    }
}
