package java.nio.file.attribute;

/** Wormhole NX jdk-extras. */
public interface FileAttribute<T> {
    String name();

    T value();
}
