package indi.etern.musichud.client.utils;

import com.google.common.util.concurrent.UncheckedExecutionException;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.client.ui.ToastUtil;
import net.minecraft.client.resources.language.I18n;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

public final class ClientMessageUtil {
    private ClientMessageUtil() {
    }

    public static String resolve(String message) {
        return message != null && message.startsWith(MusicHud.MOD_ID + ".")
                ? I18n.get(message)
                : message;
    }

    public static String of(Throwable throwable) {
        for (Throwable t = throwable; t != null; t = t.getCause()) {
            if (t instanceof TimeoutException) {
                return MusicHud.MOD_ID + ".error.cause.timeout";
            }
            if (t == t.getCause()) {
                break;
            }
        }
        Throwable cause = throwable;
        while (cause.getCause() != null
                && (cause instanceof ExecutionException
                || cause instanceof CompletionException
                || cause instanceof UncheckedExecutionException)) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    public static void showToast(String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        ToastUtil.show(resolve(message));
    }
}
