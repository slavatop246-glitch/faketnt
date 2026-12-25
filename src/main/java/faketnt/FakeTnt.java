package faketnt;

import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class FakeTnt implements ClientModInitializer {
	private static final int FUSE = 40;          // 2 секунды
	private static final int HIT_MEMORY = 100;   // удар "помнится" 5 секунд

	private boolean enabled = true;
	private boolean onlyMine = true;
	private long tick;
	private int nextId = -1000;
	private ClientLevel lastLevel;
	private final Set<UUID> dead = new HashSet<>();
	private final Map<UUID, Long> hits = new HashMap<>();
	private final List<PrimedTnt> active = new ArrayList<>();

	@Override
	public void onInitializeClient() {
		AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
			if (world.isClientSide() && entity instanceof Player) hits.put(entity.getUUID(), tick);
			return InteractionResult.PASS;
		});
		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(
			literal("ftnt")
				.then(literal("on").executes(c -> { enabled = true; return say(c.getSource(), "Включён"); }))
				.then(literal("off").executes(c -> { enabled = false; return say(c.getSource(), "Выключен"); }))
				.then(literal("mine").executes(c -> { onlyMine = true; return say(c.getSource(), "Только мои удары"); }))
				.then(literal("all").executes(c -> { onlyMine = false; return say(c.getSource(), "Все смерти игроков"); }))
		));
	}

	private static int say(FabricClientCommandSource source, String text) {
		source.sendFeedback(Component.literal("[FakeTNT] " + text));
		return 1;
	}

	private void onTick(Minecraft client) {
		ClientLevel level = client.level;
		if (level != lastLevel) {
			lastLevel = level;
			dead.clear();
			hits.clear();
			active.clear();
		}
		if (level == null || client.player == null || client.isPaused()) return;
		tick++;

		for (Player p : level.players()) {
			if (p == client.player) continue;
			UUID id = p.getUUID();
			if (!p.isDeadOrDying()) {
				dead.remove(id);
			} else if (dead.add(id)) {
				Long hitAt = hits.remove(id);
				boolean mine = hitAt != null && tick - hitAt <= HIT_MEMORY;
				if (enabled && (mine || !onlyMine)) spawn(level, p);
			}
		}

		Iterator<PrimedTnt> it = active.iterator();
		while (it.hasNext()) {
			PrimedTnt tnt = it.next();
			if (tnt.getFuse() <= 1 || tnt.isRemoved()) {
				level.addParticle(ParticleTypes.EXPLOSION_EMITTER, tnt.getX(), tnt.getY(), tnt.getZ(), 0, 0, 0);
				level.playLocalSound(tnt.getX(), tnt.getY(), tnt.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 2f, 1f, false);
				tnt.discard();
				it.remove();
			}
		}
	}

	private void spawn(ClientLevel level, Player p) {
		PrimedTnt tnt = new PrimedTnt(level, p.getX(), p.getY(), p.getZ(), null);
		tnt.setId(nextId--); // отрицательный id не пересечётся с серверными
		tnt.setFuse(FUSE);
		level.addEntity(tnt);
		level.playLocalSound(p.getX(), p.getY(), p.getZ(), SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1f, 1f, false);
		active.add(tnt);
	}
}
