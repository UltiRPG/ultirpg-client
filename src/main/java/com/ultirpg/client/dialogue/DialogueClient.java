package com.ultirpg.client.dialogue;

import com.ultirpg.client.network.DialoguePayload;
import com.ultirpg.client.network.DialogueReplyPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;

import java.util.List;

/**
 * Connects the dialogue window to the server, which owns every line, choice and rule.
 */
public final class DialogueClient {

    private final DialogueImageStore images = new DialogueImageStore(
            FabricLoader.getInstance().getGameDir().resolve("ultirpg-client/dialogue-images"),
            (hash, offset, urgent) -> send(DialogueReplyPayload.get(hash, offset, urgent)));
    /** The dialogue the server is still running, or null. */
    private Session current;

    private DialogueClient() {
    }

    public static void register() {
        PayloadTypeRegistry.playC2S().register(DialogueReplyPayload.ID, DialogueReplyPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(DialoguePayload.ID, DialoguePayload.CODEC);

        DialogueStage.registerShader();

        DialogueClient dialogues = new DialogueClient();
        // The server announces its channels right after joining. Older servers never announce this one.
        C2SPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(DialoguePayload.CHANNEL_ID)) {
                sender.sendPacket(DialogueReplyPayload.hello(DialogueReplyPayload.PROTOCOL_VERSION));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(DialoguePayload.ID, (payload, context) ->
                dialogues.receive(context.client(), payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            dialogues.current = null;
            dialogues.images.disconnected();
        }));
        ClientTickEvents.END_CLIENT_TICK.register(client -> dialogues.images.tick());
    }

    private void receive(MinecraftClient client, DialoguePayload payload) {
        if (payload.type() == DialoguePayload.IMAGES) {
            images.update(payload.images());
        } else if (payload.type() == DialoguePayload.PIECE) {
            images.receive(payload.piece().hash(), payload.piece().offset(), payload.piece().content());
        } else if (payload.type() == DialoguePayload.OPEN) {
            if (client.currentScreen instanceof HandledScreen<?>) {
                client.player.closeHandledScreen(); // also tells the server, which setScreen alone would not
            }
            Session session = new Session(payload);
            client.setScreen(session.screen); // closes an older window first
            current = session;
        } else if (current != null && current.id == payload.session()) {
            // Anything else is late news about a window the player already closed.
            if (payload.type() == DialoguePayload.UPDATE) {
                current.update(payload);
            } else {
                Session ended = current;
                current = null;
                ended.screen.end();
            }
        }
    }

    private static void send(DialogueReplyPayload payload) {
        if (ClientPlayNetworking.canSend(DialogueReplyPayload.ID)) {
            ClientPlayNetworking.send(payload);
        }
    }

    private final class Session implements DialogueHandler {

        private final int id;
        private final DialogueScreen screen;
        private int number;
        private List<String> choiceIds;

        Session(DialoguePayload first) {
            id = first.session();
            number = first.screen();
            choiceIds = first.choiceIds();
            screen = new DialogueScreen(first.scene(), this, images);
        }

        void update(DialoguePayload next) {
            // Set before showing: a running skip answers the new scene right away.
            number = next.screen();
            choiceIds = next.choiceIds();
            screen.show(next.scene());
        }

        @Override
        public void choose(int index) {
            send(DialogueReplyPayload.answer(id, number, choiceIds.get(index)));
        }

        @Override
        public void closed() {
            if (current == this) {
                current = null;
            }
            send(DialogueReplyPayload.close(id));
        }
    }
}
