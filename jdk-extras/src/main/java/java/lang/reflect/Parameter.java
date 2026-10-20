package java.lang.reflect;

import java.lang.annotation.Annotation;

/**
 * Wormhole NX jdk-extras: minimal java.lang.reflect.Parameter. The Clearwing runtime keeps no
 * parameter names or parameter annotations, so getName() is synthetic and getAnnotation() is null.
 */
public final class Parameter implements AnnotatedElement {
    private final String name;
    private final int modifiers;
    private final Method executable;
    private final int index;
    private final Class<?> type;

    Parameter(String name, int modifiers, Method executable, int index, Class<?> type) {
        this.name = name;
        this.modifiers = modifiers;
        this.executable = executable;
        this.index = index;
        this.type = type;
    }

    public String getName() {
        return name;
    }

    public boolean isNamePresent() {
        return false;
    }

    public int getModifiers() {
        return modifiers;
    }

    public Method getDeclaringExecutable() {
        return executable;
    }

    public Class<?> getType() {
        return type;
    }

    public Type getParameterizedType() {
        return type;
    }

    public boolean isVarArgs() {
        return executable.isVarArgs() && index == executable.getParameterTypes().length - 1;
    }

    @Override
    public <T extends Annotation> T getAnnotation(Class<T> annotationClass) {
        return null;
    }

    @Override
    public Annotation[] getAnnotations() {
        return new Annotation[0];
    }

    @Override
    public Annotation[] getDeclaredAnnotations() {
        return new Annotation[0];
    }

    @Override
    public boolean isAnnotationPresent(Class<? extends Annotation> annotationClass) {
        return false;
    }

    @Override
    public String toString() {
        return type.getName() + " " + name;
    }
}
