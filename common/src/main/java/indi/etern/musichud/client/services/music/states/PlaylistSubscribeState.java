package indi.etern.musichud.client.services.music.states;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Playlist;
import indi.etern.musichud.beans.music.UserCategoryPlaylists;
import indi.etern.musichud.beans.music.actions.SubscribableType;
import indi.etern.musichud.beans.music.actions.SubscribeAction;
import indi.etern.musichud.beans.result.ActionResult;
import indi.etern.musichud.beans.result.MessagedResult;
import indi.etern.musichud.client.dto.UserCollections;
import indi.etern.musichud.client.services.music.MusicService;
import indi.etern.musichud.client.utils.ClientMessageUtil;
import indi.etern.musichud.network.RequestResponseManager;
import indi.etern.musichud.network.payloads.requestResponseCycle.SubscribeRequest;
import indi.etern.musichud.network.payloads.requestResponseCycle.SubscribeResponse;
import indi.etern.musichud.utils.collections.ObservableSequencedSet;

import java.time.Duration;

public class PlaylistSubscribeState extends SubscribeState<Playlist> {
    private static final MusicService musicService = MusicService.getInstance();

    public PlaylistSubscribeState(long id) {
        super(id, Playlist.class,
                (id1) -> musicService.loadPlaylistDetail(id1, false),
                () -> musicService.loadUserCollections(false)
                        .thenApply((UserCollections userCollections) ->
                                userCollections.getUserCategoryPlaylists().getSubscribedPlaylist()
                        ),
                ((playlist, subscribed) -> {
                    musicService.loadUserCollections(false)
                            .thenAccept(userCollections -> {
                                UserCategoryPlaylists categoryPlaylists = userCollections.getUserCategoryPlaylists();
                                if (categoryPlaylists == null) {
                                    return;
                                }
                                ObservableSequencedSet<Playlist> subscribedPlaylist = categoryPlaylists.getSubscribedPlaylist();
                                if (subscribedPlaylist == null) {
                                    return;
                                }
                                ObservableSequencedSet.EditHandle<Playlist> editHandle = subscribedPlaylist.beginEdit();
                                SubscribeAction action;
                                if (subscribed) {
                                    action = SubscribeAction.SUBSCRIBE;
                                    subscribedPlaylist.addFirst(playlist);
                                } else {
                                    action = SubscribeAction.UNSUBSCRIBE;
                                    subscribedPlaylist.remove(playlist);
                                }
                                RequestResponseManager.send(
                                        new SubscribeRequest(id, SubscribableType.PLAYLIST, action),
                                        SubscribeResponse.class, Duration.ofSeconds(10)
                                ).thenAccept(subscribeResponse -> {
                                    MessagedResult<Void> result = subscribeResponse.getResult();
                                    if (result.actionResult() == ActionResult.SUCCESS) {
                                        editHandle.commit();
                                    } else {
                                        editHandle.rollback();
                                        ClientMessageUtil.showToast(result.message() == null || result.message().isBlank()
                                                ? MusicHud.MOD_ID + ".error.subscribe" : result.message());
                                    }
                                }).exceptionally(e -> {
                                    editHandle.rollback();
                                    ClientMessageUtil.showToast(ClientMessageUtil.of(e));
                                    return null;
                                });
                            });
                })
        );
    }
}
