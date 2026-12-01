package com.tenio.spring.boot.annotation;

import com.tenio.core.command.client.ExecutionMode;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;
import org.springframework.stereotype.Component;

/** Registers a Spring bean with TenIO as a {@link com.tenio.core.bootstrap.annotation.ClientCommand}. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Component
@com.tenio.core.bootstrap.annotation.ClientCommand(0)
public @interface ClientCommand {

  /** @return TenIO startup profiles that admit the registration */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "profile")
  String[] profile() default {};

  /** @return the command code */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "value")
  short value();

  /** @return the command execution mode */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "execution")
  ExecutionMode execution() default ExecutionMode.INLINE;

  /** @return the maximum pending command count per execution lane */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "mailboxCapacity")
  int mailboxCapacity() default com.tenio.core.bootstrap.annotation.ClientCommand.DEFAULT_MAILBOX_CAPACITY;

  /** @return the display name for command diagnostics */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "name")
  String name() default "";

  /** @return the command description */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "description")
  String description() default "";

  /** @return the sustained request rate, with zero disabling the limit */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "requestsPerSecond")
  int requestsPerSecond() default 0;

  /** @return the burst capacity, with zero using the configured rate */
  @AliasFor(annotation = com.tenio.core.bootstrap.annotation.ClientCommand.class, attribute = "burst")
  int burst() default 0;
}
