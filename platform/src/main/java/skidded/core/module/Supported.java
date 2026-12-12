package skidded.core.module;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A module's version range, bounds included: {@code @Supported(from = "1.8.9", to = "1.8.9")} for a 1.8.9-only
 * module. Empty {@code to} = no upper bound. Mandatory on every module: the manager refuses to register a module
 * without a range and refuses to enable a module outside its range.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Supported {
    String from();

    String to() default "";
}
