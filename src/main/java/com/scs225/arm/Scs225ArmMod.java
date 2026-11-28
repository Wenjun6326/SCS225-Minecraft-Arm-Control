package com.scs225.arm;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SCS225 机械臂 Minecraft 客户端模组入口。
 */
public final class Scs225ArmMod implements ClientModInitializer {
    public static final String MOD_ID = "scs225_arm";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private ArmController controller;

    @Override
    public void onInitializeClient() {
        controller = new ArmController();
        controller.init();
        ClientTickEvents.END_CLIENT_TICK.register(controller::tick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                Scs225Commands.register(dispatcher, controller));
    }
}
