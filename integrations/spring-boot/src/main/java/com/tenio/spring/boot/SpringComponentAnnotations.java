package com.tenio.spring.boot;

import com.tenio.core.bootstrap.injector.ComponentAnnotations;
import java.lang.annotation.Annotation;
import java.util.HashMap;
import java.util.Map;
import org.springframework.core.annotation.MergedAnnotations;

/** Resolves and caches Spring-composed TenIO registration metadata per class. */
final class SpringComponentAnnotations implements ComponentAnnotations {

  private final ClassValue<Map<Class<? extends Annotation>, Annotation>> registrations =
      new ClassValue<>() {
        @Override
        protected Map<Class<? extends Annotation>, Annotation> computeValue(Class<?> type) {
          var merged = MergedAnnotations.from(type, MergedAnnotations.SearchStrategy.INHERITED_ANNOTATIONS);
          var found = new HashMap<Class<? extends Annotation>, Annotation>();
          for (var candidate : TYPES) {
            var annotation = type.getAnnotation(candidate);
            if (annotation != null) {
              found.put(candidate, annotation);
            } else {
              merged.get(candidate).synthesize(candidateAnnotation -> candidateAnnotation.isPresent())
                  .ifPresent(value -> found.put(candidate, value));
            }
          }
          return Map.copyOf(found);
        }
      };

  @Override
  public <A extends Annotation> A find(Class<?> type, Class<A> annotation) {
    return annotation.cast(registrations.get(type).get(annotation));
  }
}
