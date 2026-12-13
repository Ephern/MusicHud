package indi.etern.musichud.throwable;

public class ApiException extends RuntimeException {
    public ApiException(Throwable cause) {
        super(cause);
    }

    public ApiException() {
        super();
    }

    public ApiException(String s) {
        super(s);
    }

    public ApiException(String s, Throwable cause) {
        super(s, cause);
    }

    public static boolean isTransportFailure(Throwable throwable) {
        for (Throwable t = throwable; t != null; t = t.getCause()) {
            if (t instanceof ApiTransportException) {
                return true;
            }
            if (t == t.getCause()) {
                break;
            }
        }
        return false;
    }

    @Override
    public String getMessage() {
        String message = super.getMessage();
        if (message == null || message.isBlank()) {
            return "Unable to connect to API server | 无法连接到 API 服务器";
        } else {
            return message;
        }
    }
}
