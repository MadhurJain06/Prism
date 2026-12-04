package com.prism.persistence.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class PromotionJsonConfiguration {
    @Bean
    ObjectMapper promotionConfigurationObjectMapper() {
        return JsonMapper.builder().findAndAddModules().build();
    }
}
