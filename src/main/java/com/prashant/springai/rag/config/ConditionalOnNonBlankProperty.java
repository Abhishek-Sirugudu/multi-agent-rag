package com.prashant.springai.rag.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Map;

/**
 * Matches when the given property resolves to a non-blank string.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(ConditionalOnNonBlankProperty.NonBlankPropertyCondition.class)
public @interface ConditionalOnNonBlankProperty {

  String value();

  class NonBlankPropertyCondition implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
      Map<String, Object> attrs = metadata.getAnnotationAttributes(ConditionalOnNonBlankProperty.class.getName());
      if (attrs == null) {
        return false;
      }
      String propertyName = (String) attrs.get("value");
      String propertyValue = context.getEnvironment().getProperty(propertyName);
      return StringUtils.hasText(propertyValue);
    }
  }
}
