package com.tenio.spring.boot.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;
import org.springframework.stereotype.Component;

/** Registers a Spring bean with TenIO as a {@link com.tenio.core.bootstrap.annotation.RestController}. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Component
@com.tenio.core.bootstrap.annotation.RestController
public @interface RestController {

  /** @return TenIO startup profiles that admit the registration */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.RestController.class, attribute = "profile")
  String[] profile() default {};

  /** @return the TenIO REST path prefix */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.RestController.class, attribute = "value")
  String value() default "";
}
