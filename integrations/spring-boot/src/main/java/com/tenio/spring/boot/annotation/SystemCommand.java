package com.tenio.spring.boot.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;
import org.springframework.stereotype.Component;

/** Registers a Spring bean with TenIO as a {@link com.tenio.core.bootstrap.annotation.SystemCommand}. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Component
@com.tenio.core.bootstrap.annotation.SystemCommand
public @interface SystemCommand {

  /** @return TenIO startup profiles that admit the registration */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.SystemCommand.class, attribute = "profile")
  String[] profile() default {};

  /** @return the system command label */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.SystemCommand.class, attribute = "label")
  String label() default "";

  /** @return the command usage hints */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.SystemCommand.class, attribute = "usage")
  String[] usage() default {""};

  /** @return the command description */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.SystemCommand.class, attribute = "description")
  String description() default "";

  /** @return whether the command runs in the background */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.SystemCommand.class, attribute = "isBackgroundRunning")
  boolean isBackgroundRunning() default false;
}
