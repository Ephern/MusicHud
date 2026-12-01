package indi.etern.musichud.throwable;

/** API server unreachable (connection, DNS or timeout). */
public class ApiTransportException extends ApiException {
    public ApiTransportException(Throwable cause) {
        super(cause);
    }
}
