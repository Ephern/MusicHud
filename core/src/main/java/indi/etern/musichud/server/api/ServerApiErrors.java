package indi.etern.musichud.server.api;

import com.google.common.util.concurrent.UncheckedExecutionException;
import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Playlist;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.network.IPlayerClient;
import indi.etern.musichud.throwable.ApiException;
import indi.etern.musichud.throwable.MusicCollectionLoadException;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

public final class ServerApiErrors {
    private ServerApiErrors() {
    }

    public static String apiServerMessageKey(IPlayerClient player) {
        return MusicHud.MOD_ID + (player != null && player.getClientType() == IPlayerClient.ClientType.LOCAL
                ? ".error.client.apiServer"
                : ".error.server.apiServer");
    }

    public static String messageFor(IPlayerClient player, Throwable throwable) {
        if (ApiException.isTransportFailure(throwable)) {
            return apiServerMessageKey(player);
        }
        Throwable cause = unwrap(throwable);
        if (cause instanceof MusicCollectionLoadException e) {
            return MusicHud.MOD_ID + (e.getType() == Playlist.class
                    ? ".text.playlistLoadFailed"
                    : ".text.albumLoadFailed");
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    public static <T> MessagedResult<T> fail(IPlayerClient player, Throwable throwable, T fallback) {
        return MessagedResult.fail(messageFor(player, throwable), fallback);
    }

    private static Throwable unwrap(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null
                && (cause instanceof ExecutionException
                || cause instanceof CompletionException
                || cause instanceof UncheckedExecutionException)) {
            cause = cause.getCause();
        }
        return cause;
    }
}
