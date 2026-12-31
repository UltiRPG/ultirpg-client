package com.ultirpg.client.enhance;

import com.ultirpg.client.network.ForgePayload;
import com.ultirpg.client.network.ForgeReplyPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;

/** Connects the enhancement and inheritance windows to the server, which owns every number, rule and result. */
public final class ForgeClient {

    /** Ticks after which an unanswered request is given up. */
    private static final int PATIENCE = 200;

    private ForgeSettings settings = ForgeSettings.NONE;
    /** The window the server opened, or null. */
    private Session current;

    private ForgeClient() {
    }

    public static void register() {
        PayloadTypeRegistry.playC2S().register(ForgeReplyPayload.ID, ForgeReplyPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ForgePayload.ID, ForgePayload.CODEC);

        ForgeClient forge = new ForgeClient();
        C2SPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(ForgePayload.CHANNEL_ID)) {
                sender.sendPacket(ForgeReplyPayload.hello(ForgeReplyPayload.PROTOCOL_VERSION));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(ForgePayload.ID, (payload, context) ->
                forge.receive(context.client(), payload.message()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            forge.settings = ForgeSettings.NONE;
            forge.current = null;
        }));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (forge.current != null) {
                forge.current.tick();
            }
        });
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> forge.settings.describe(stack, lines));
    }

    private void receive(MinecraftClient client, ForgePayload.Message message) {
        if (message instanceof ForgePayload.Settings received) {
            settings = received.settings();
        } else if (message instanceof ForgePayload.Open open) {
            if (client.currentScreen instanceof HandledScreen<?>) {
                client.player.closeHandledScreen(); // also tells the server, which setScreen alone would not
            }
            Session session = new Session(open.session());
            session.open(ForgeTab.ENHANCE); // closes an older window first
            current = session;
        } else if (current != null) {
            current.receive(message);
        }
    }

    private static void send(ForgeReplyPayload payload) {
        if (ClientPlayNetworking.canSend(ForgeReplyPayload.ID)) {
            ClientPlayNetworking.send(payload);
        }
    }

    private final class Session implements EnhanceHandler, InheritHandler {

        private final int id;
        private EnhanceScreen enhance;
        private InheritScreen inherit;
        /** The latest offer. A request names it, so the server never charges for one the player has not seen. */
        private int offer;
        /** Ticks left to wait for the answer to a request, or 0. */
        private int patience;

        Session(int id) {
            this.id = id;
        }

        void tick() {
            if (patience > 0 && --patience == 0) {
                cancel();
            }
        }

        private void cancel() {
            enhance.cancel();
            if (inherit != null) {
                inherit.cancel();
            }
        }

        void receive(ForgePayload.Message message) {
            switch (message) {
                case ForgePayload.Offer shown -> {
                    offer = shown.id();
                    enhance.show(shown.slot(), shown.offer());
                }
                case ForgePayload.Refuse refused -> enhance.refuse(refused.slot(), refused.highest());
                case ForgePayload.Result ended -> {
                    patience = 0;
                    offer = ended.id();
                    enhance.finish(ended.result(), ended.next());
                }
                case ForgePayload.OfferInherit shown -> {
                    offer = shown.id();
                    inherit.show(shown.source(), shown.target(), shown.offer());
                }
                case ForgePayload.RefuseInherit refused -> inherit.refuse(refused.source(), refused.target());
                case ForgePayload.Inherited ended -> {
                    patience = 0;
                    inherit.finish();
                }
                case ForgePayload.Cancel cancelled -> {
                    patience = 0;
                    cancel();
                }
                case ForgePayload.End ended -> MinecraftClient.getInstance().setScreen(null);
                case ForgePayload.Settings settings -> { } // handled before
                case ForgePayload.Open open -> { }
            }
        }

        @Override
        public void open(ForgeTab tab) {
            // A new screen each time, so nothing chosen earlier can still be waiting on it
            if (tab == ForgeTab.ENHANCE) {
                enhance = new EnhanceScreen(this);
                MinecraftClient.getInstance().setScreen(enhance);
            } else {
                inherit = new InheritScreen(this);
                MinecraftClient.getInstance().setScreen(inherit);
            }
        }

        @Override
        public void closed() {
            if (current == this) {
                current = null;
            }
            send(ForgeReplyPayload.close(id));
        }

        @Override
        public void select(int slot) {
            send(ForgeReplyPayload.select(slot));
        }

        @Override
        public void enhance(int slot) {
            patience = PATIENCE;
            send(ForgeReplyPayload.enhance(offer));
        }

        @Override
        public ForgeRank rank(ItemStack stack) {
            return settings.rank(stack);
        }

        @Override
        public void select(int source, int target) {
            send(ForgeReplyPayload.selectInherit(source, target));
        }

        @Override
        public void inherit(int source, int target) {
            patience = PATIENCE;
            send(ForgeReplyPayload.inherit(offer));
        }
    }
}
