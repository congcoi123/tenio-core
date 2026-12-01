package com.tenio.spring.boot;

import com.tenio.core.ApplicationLauncher;
import com.tenio.core.bootstrap.Bootstrapper;
import com.tenio.core.bootstrap.annotation.Bootstrap;
import com.tenio.core.bootstrap.injector.ComponentAnnotations;
import com.tenio.core.bootstrap.injector.Injector;
import com.tenio.core.configuration.constant.CoreConstant;
import com.tenio.core.server.Server;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

/** Starts TenIO after application beans are ready and stops it when the context closes. */
final class TenioLifecycle implements SmartLifecycle {

  private final ConfigurableApplicationContext context;
  private volatile Server server;

  TenioLifecycle(ConfigurableApplicationContext context) {
    this.context = context;
  }

  @Override
  public synchronized void start() {
    if (server != null) {
      return;
    }
    var path = context.getEnvironment().getProperty("tenio.config");
    if (path != null && !Files.isRegularFile(Path.of(path))) {
      throw new IllegalArgumentException("TenIO configuration file does not exist: " + path);
    }
    try {
      var beans = applicationBeans();
      var types = frameworkTypes();
      types.addAll(beans.keySet());
      var bootstrap = new Bootstrapper(new Injector(types, beans, new SpringComponentAnnotations()));
      server = ApplicationLauncher.startEmbedded(EntryPoint.class,
          path == null ? null : new String[] {path}, bootstrap);
    } catch (Exception exception) {
      throw new IllegalStateException("Could not start TenIO", exception);
    }
  }

  private Map<Class<?>, Object> applicationBeans() {
    var beans = new HashMap<Class<?>, Object>();
    for (var annotation : ComponentAnnotations.TYPES) {
      for (var name : context.getBeanFactory().getBeanNamesForAnnotation(annotation)) {
        if (!context.isSingleton(name)) {
          throw new IllegalArgumentException("TenIO requires a singleton bean: " + name);
        }
        var bean = context.getBean(name);
        if (AopUtils.isAopProxy(bean)) {
          throw new IllegalArgumentException("Apply Spring advice to a service used by " + name);
        }
        var previous = beans.putIfAbsent(bean.getClass(), bean);
        if (previous != null && previous != bean) {
          throw new IllegalArgumentException("Multiple TenIO beans of type " + bean.getClass());
        }
      }
    }
    return beans;
  }

  private Set<Class<?>> frameworkTypes() throws ClassNotFoundException {
    var scanner = new ClassPathScanningCandidateComponentProvider(false, context.getEnvironment());
    scanner.setResourceLoader(context);
    for (var annotation : ComponentAnnotations.TYPES) {
      scanner.addIncludeFilter(new AnnotationTypeFilter(annotation));
    }
    var types = new HashSet<Class<?>>();
    for (var name : List.of(CoreConstant.DEFAULT_BOOTSTRAP_PACKAGE, CoreConstant.DEFAULT_EVENT_PACKAGE,
        CoreConstant.DEFAULT_COMMAND_PACKAGE, CoreConstant.DEFAULT_SCHEDULER_PACKAGE,
        CoreConstant.DEFAULT_REST_CONTROLLER_PACKAGE)) {
      for (var definition : scanner.findCandidateComponents(name)) {
        types.add(ClassUtils.forName(definition.getBeanClassName(), context.getClassLoader()));
      }
    }
    return types;
  }

  @Override
  public synchronized void stop() {
    if (server != null) {
      try {
        server.shutdown();
      } finally {
        server = null;
      }
    }
  }

  @Override
  public boolean isRunning() {
    return server != null;
  }

  @Bootstrap
  private static final class EntryPoint {
  }
}
