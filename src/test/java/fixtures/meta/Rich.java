package fixtures.meta;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Annotation with every value shape the parser has to convert. */
@Retention(RetentionPolicy.RUNTIME)
public @interface Rich {

    int[] numbers() default {};

    char letter() default ' ';

    Class<?> type() default Object.class;

    String[] names() default {};

    Thread.State state() default Thread.State.NEW;

    Deprecated nested() default @Deprecated;
}
