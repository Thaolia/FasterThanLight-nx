package java.nio.file;

/** Wormhole NX jdk-extras: the subset of StandardOpenOption honoured by this Files implementation. */
public enum StandardOpenOption implements OpenOption {
    READ, WRITE, APPEND, TRUNCATE_EXISTING, CREATE, CREATE_NEW, DELETE_ON_CLOSE, SPARSE, SYNC, DSYNC
}
