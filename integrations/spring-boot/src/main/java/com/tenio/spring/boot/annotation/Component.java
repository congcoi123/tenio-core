package com.tenio.spring.boot.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;

/** Registers a Spring bean with TenIO as a {@link com.tenio.core.bootstrap.annotation.Component}. */
@Documented
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@org.springframework.stereotype.Component
@com.tenio.core.bootstrap.annotation.Component
public @interface Component {

  /** @return TenIO startup profiles that admit the registration */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.Component.class, attribute = "profile")
  String[] profile() default {};
}
