package java.nio.file;

/** Wormhole NX jdk-extras. */
public class DirectoryNotEmptyException extends FileSystemException {
    public DirectoryNotEmptyException(String dir) {
        super(dir);
    }
}
