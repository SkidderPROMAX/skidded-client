package skidded.core.module;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * La plage de versions d'un module, bornes comprises : {@code @Supported(from = "1.8.9", to = "1.8.9")} pour un module de 1.8.9
 * seulement. {@code to} vide = pas de borne haute. Obligatoire sur chaque module : le gestionnaire refuse d'enregistrer un module
 * sans plage et refuse d'activer un module hors de sa plage.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Supported {
    String from();

    String to() default "";
}
