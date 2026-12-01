package com.tenio.spring.boot;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

/** Registers the embedded TenIO server when the application enables it. */
@AutoConfiguration
@ConditionalOnProperty(name = "tenio.enabled", havingValue = "true")
public class TenioAutoConfiguration {

  @Bean
  TenioLifecycle tenioLifecycle(ConfigurableApplicationContext context) {
    return new TenioLifecycle(context);
  }
}
