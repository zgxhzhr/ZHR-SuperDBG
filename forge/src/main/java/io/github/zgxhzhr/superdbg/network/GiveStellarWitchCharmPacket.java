package io.github.zgxhzhr.superdbg.network;

import io.github.zgxhzhr.superdbg.Constants;
import io.github.zgxhzhr.superdbg.entity.StellarWitchCharmSupport;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端→服务端：实体编辑器「杂项」页的「获取星之魔女魂符」按钮。
 * <p>
 * 仅当目标实体是万法皆通（touhou_little_maid_spell）的星之魔女 boss 时可用。
 * 服务端以自身注册表二次校验目标类型（-1 表示编辑者自己，与实体编辑器提交一致），
 * 再反射调用万法皆通官方的魂符构造，绑定请求者 UUID 后直接放入其背包。
 */
public record GiveStellarWitchCharmPacket(int entityId) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
    }

    public static GiveStellarWitchCharmPacket decode(FriendlyByteBuf buf) {
        return new GiveStellarWitchCharmPacket(buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctxSupplier) {
        NetworkEvent.Context ctx = ctxSupplier.get();
        ctx.enqueueWork(() -> handleOnServer(ctx));
        ctx.setPacketHandled(true);
    }

    private void handleOnServer(NetworkEvent.Context ctx) {
        ServerPlayer player = ctx.getSender();
        if (player == null || !player.isCreative()) {
            return;
        }
        // -1 表示编辑者自己（星之魔女不可能是自己，此处仅作统一处理）
        Entity target = entityId == -1 ? player : player.level().getEntity(entityId);
        if (!StellarWitchCharmSupport.isStellarWitch(target)) {
            player.displayClientMessage(Component.literal("§c目标不是星之魔女，无法获取誓约信物"), false);
            return;
        }
        ItemStack charm = StellarWitchCharmSupport.createSoulCharm(player.getUUID());
        if (charm.isEmpty()) {
            player.displayClientMessage(Component.literal(
                    "§c无法生成星之魔女魂符：请确认已安装万法皆通与车万女仆，且其数据包模板可用"), false);
            return;
        }
        int free = player.getInventory().getFreeSlot();
        if (free >= 0) {
            player.getInventory().setItem(free, charm);
        } else {
            player.drop(charm, false);
        }
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        player.inventoryMenu.broadcastChanges();
        Constants.LOG.info("[SuperDbg] 星之魔女誓约信物已发放给 {}（目标实体 id={}）",
                player.getName().getString(), entityId);
    }
}
