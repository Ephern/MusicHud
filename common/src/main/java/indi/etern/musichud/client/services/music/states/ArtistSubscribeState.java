package indi.etern.musichud.client.services.music.states;

import indi.etern.musichud.MusicHud;
import indi.etern.musichud.beans.music.Artist;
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

public class ArtistSubscribeState extends SubscribeState<Artist> {
    private static final MusicService musicService = MusicService.getInstance();

    public ArtistSubscribeState(long id) {
        super(id, Artist.class,
                (id1) -> musicService.loadArtist(id1, false),
                () -> musicService.loadUserCollections(false)
                        .thenApply(UserCollections::getSubscribedArtists),
                ((artist, subscribed) -> {
                    musicService.loadUserCollections(false)
                            .thenAccept(userCollections -> {
                                ObservableSequencedSet<Artist> subscribedArtists = userCollections.getSubscribedArtists();
                                ObservableSequencedSet.EditHandle<Artist> editHandle = subscribedArtists.beginEdit();
                                SubscribeAction action;
                                if (subscribed) {
                                    action = SubscribeAction.SUBSCRIBE;
                                    subscribedArtists.addFirst(artist);
                                } else {
                                    action = SubscribeAction.UNSUBSCRIBE;
                                    subscribedArtists.remove(artist);
                                }
                                RequestResponseManager.send(
                                        new SubscribeRequest(id, SubscribableType.ARTIST, action),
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
