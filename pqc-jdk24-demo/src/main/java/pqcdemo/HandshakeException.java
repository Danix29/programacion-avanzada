package pqcdemo;

import java.io.IOException;

public final class HandshakeException extends IOException {
    private static final long serialVersionUID = 1L;

    public HandshakeException(String message) { super(message); }
    public HandshakeException(String message, Throwable cause) { super(message, cause); }
}
