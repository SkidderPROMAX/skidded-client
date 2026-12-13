package skidded.platform.host;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.lwjgl.input.Keyboard;
import net.minecraft.block.state.BlockState;
import net.minecraft.block.state.property.Property;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.entity.EnderEyeEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.FishingBobberEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.mob.monster.Monster;
import net.minecraft.entity.living.mob.passive.animal.AnimalEntity;
import net.minecraft.entity.living.mob.passive.animal.SheepEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.inventory.menu.ChestMenu;
import net.minecraft.inventory.menu.InventoryMenu;
import net.minecraft.entity.projectile.EnderPearlEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.LiteralText;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.HitResult;
import skidded.core.math.BlockPos;
import skidded.core.math.MathUtil;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;
import skidded.core.module.BlockView;
import skidded.core.module.Capability;
import skidded.core.module.ClickType;
import skidded.core.module.ContainerView;
import skidded.core.module.Dimension;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Host;
import skidded.core.module.ItemView;
import skidded.core.module.Key;
import skidded.core.module.PlayerView;
import skidded.core.net.PacketPort;
import skidded.platform.Platform;

/**
 * Host of 1.8.9, Feather names. Reads (player, entities, blocks, latency) and local display are wired; the action capabilities
 * are added along with the modules that need them, and capabilities() declares only what is wired.
 */
public final class ClientHost implements Host {
    private static final Set<Capability> CAPABILITIES = Collections.unmodifiableSet(EnumSet.of(
            Capability.CHAT_SEND, Capability.CHAT_RECEIVE, Capability.COMMANDS, Capability.PRINT, Capability.PLAYER, Capability.ENTITIES,
            Capability.BLOCKS, Capability.PING, Capability.HUD, Capability.INPUT, Capability.SLOT, Capability.ROTATE, Capability.ATTACK,
            Capability.VELOCITY, Capability.INTERACT, Capability.CONTAINER, Capability.RESET, Capability.KEYBOARD));

    private final ClientPacketPort packets = new ClientPacketPort();

    @Override
    public String mcVersion() {
        return GameVersion.current();
    }

    @Override
    public Set<Capability> capabilities() {
        return CAPABILITIES;
    }

    @Override
    public long nanos() {
        return System.nanoTime();
    }

    @Override
    public boolean inWorld() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.world != null;
    }

    @Override
    public PlayerView player() {
        Minecraft mc = Minecraft.getInstance();
        LocalClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return null;
        ItemView[] bar = new ItemView[9];
        for (int i = 0; i < 9; i++) bar[i] = item(p.inventory.items[i]);
        return new PlayerView(new Vec3(p.x, p.y, p.z), Rotation.of(p.yaw, p.pitch), new Vec3(p.velocityX, p.velocityY, p.velocityZ), p.onGround,
                p.isInWater(), p.isSprinting(), p.isSneaking(), p.getHealth(), p.getHungerManager().getFoodLevel(), p.getEyeHeight(),
                p.inventory.selectedSlot, dimension(p.dimension), bar);
    }

    @Override
    public List<EntityView> entities() {
        Minecraft mc = Minecraft.getInstance();
        List<EntityView> views = new ArrayList<EntityView>();
        if (mc.player == null || mc.world == null) return views;
        for (Entity e : new ArrayList<Entity>(mc.world.entities)) {
            if (e != mc.player && e.isAlive()) views.add(view(e));
        }
        return views;
    }

    @Override
    public BlockView block(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.world == null) return null;
        BlockState state = mc.world.getBlockState(new net.minecraft.util.math.BlockPos(pos.x, pos.y, pos.z));
        int age = -1;
        for (Property property : state.properties()) {
            if (property.getName().equals("age") && property.getType() == Integer.class) age = ((Integer) state.get(property)).intValue();
        }
        return new BlockView(net.minecraft.block.Block.REGISTRY.getKey(state.getBlock()).getPath(), age);
    }

    @Override
    public EntityView crosshairEntity() {
        Entity e = Minecraft.getInstance().targetEntity;
        return e == null || !e.isAlive() ? null : view(e);
    }

    @Override
    public BlockPos crosshairBlock() {
        HitResult hit = Minecraft.getInstance().crosshairTarget;
        if (hit == null || hit.type != HitResult.Type.BLOCK) return null;
        net.minecraft.util.math.BlockPos p = hit.getPos();
        return new BlockPos(p.getX(), p.getY(), p.getZ());
    }

    @Override
    public int latencyMillis() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getNetworkHandler() == null) return -1;
        PlayerInfo info = mc.getNetworkHandler().getOnlinePlayer(mc.player.getUuid());
        return info == null ? -1 : info.getPing();
    }

    @Override
    public PacketPort packets() {
        return packets;
    }

    @Override
    public void print(String line) {
        Platform.ownOutput(true);   // the display goes back through the chat hook: modules do not read back their own output
        try {
            show(line);
        } finally {
            Platform.ownOutput(false);
        }
    }

    // For the smoke: an unbracketed line reaches the incoming chat hook as a server message.
    public void probeChat(String line) {
        show(line);
    }

    private static void show(String line) {
        Minecraft.getInstance().gui.getChat().addMessage(new LiteralText(line));
    }

    // --- conversions

    private static ItemView item(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return ItemView.EMPTY;
        return new ItemView(Item.REGISTRY.getKey(stack.getItem()).getPath(), stack.size);
    }

    private static Dimension dimension(int id) {
        switch (id) {
            case 0:
                return Dimension.OVERWORLD;
            case -1:
                return Dimension.NETHER;
            case 1:
                return Dimension.END;
            default:
                return Dimension.OTHER;
        }
    }

    private static EntityKind kind(Entity e) {
        if (e instanceof PlayerEntity) return EntityKind.PLAYER;
        if (e instanceof SheepEntity) return EntityKind.SHEEP;
        if (e instanceof AnimalEntity) return EntityKind.ANIMAL;
        if (e instanceof Monster) return EntityKind.MONSTER;
        if (e instanceof EnderEyeEntity) return EntityKind.EYE_OF_ENDER;
        if (e instanceof EnderPearlEntity) return EntityKind.ENDER_PEARL;
        if (e instanceof FishingBobberEntity) return EntityKind.FISHING_BOBBER;
        if (e instanceof ItemEntity) return EntityKind.ITEM;
        return EntityKind.OTHER;
    }

    private static EntityView view(Entity e) {
        LivingEntity living = e instanceof LivingEntity ? (LivingEntity) e : null;
        boolean baby = living != null && living.isBaby();
        boolean canBreed = e instanceof AnimalEntity && !baby && !((AnimalEntity) e).isInLove() && ((AnimalEntity) e).getBreedingAge() == 0;
        boolean shearable = e instanceof SheepEntity && !baby && !((SheepEntity) e).isSheared();
        // damagedTimer is the counter that goes down each tick (written under "HurtTime"), damagedTime the maximum: read from the bytecode of LivingEntity
        return new EntityView(e.getNetworkId(), kind(e), new Vec3(e.x, e.y, e.z), new Vec3(e.velocityX, e.velocityY, e.velocityZ), e.width, e.height,
                living == null ? 0 : living.getHealth(), living == null ? 0 : living.damagedTimer, baby, canBreed, shearable, e.getName());
    }

    // --- actions

    private static KeyBinding binding(Key key) {
        GameOptions o = Minecraft.getInstance().options;
        switch (key) {
            case ATTACK:
                return o.attackKey;
            case USE:
                return o.useKey;
            case FORWARD:
                return o.forwardKey;
            case BACK:
                return o.backKey;
            case LEFT:
                return o.leftKey;
            case RIGHT:
                return o.rightKey;
            case JUMP:
                return o.jumpKey;
            case SNEAK:
                return o.sneakKey;
            case SPRINT:
                return o.sprintKey;
            default:
                throw new IllegalArgumentException("unknown key: " + key);
        }
    }

    @Override
    public boolean isDown(Key key) {
        // options do not exist yet while the client entrypoint runs (modules restored at startup)
        return Minecraft.getInstance().options != null && binding(key).isPressed();
    }

    @Override
    public boolean isKeyDown(String name) {
        return Keyboard.isKeyDown(Keyboard.getKeyIndex(name));   // the names in Keys are those of LWJGL 2
    }

    @Override
    public void click(Key key) {
        if (Minecraft.getInstance().options != null) KeyBinding.click(binding(key).getKeyCode());
    }

    @Override
    public void hold(Key key, boolean down) {
        if (Minecraft.getInstance().options != null) KeyBinding.set(binding(key).getKeyCode(), down);
    }

    @Override
    public void selectSlot(int slot) {
        if (slot < 0 || slot > 8) throw new IllegalArgumentException("hotbar slot: 0 to 8, not " + slot);
        requirePlayer().inventory.selectedSlot = slot;   // the game sends the change to the server on the next tick
    }

    @Override
    public void setRotation(double yaw, double pitch) {
        LocalClientPlayerEntity p = requirePlayer();
        p.yaw = (float) MathUtil.continuousYaw(p.yaw, yaw);
        p.pitch = (float) pitch;
    }

    @Override
    public void attack(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        LocalClientPlayerEntity p = requirePlayer();
        Entity target = mc.world.getEntity(entityId);
        if (target == null) throw new IllegalArgumentException("entity not found: " + entityId);
        p.swingArm();   // like the game's click: the swing first, then the attack
        mc.interactionManager.attackEntity(p, target);
    }

    private static LocalClientPlayerEntity requirePlayer() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.world == null) throw new IllegalStateException("not in game");
        return mc.player;
    }

    @Override
    public void breakBlock(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        LocalClientPlayerEntity p = requirePlayer();
        net.minecraft.util.math.BlockPos at = new net.minecraft.util.math.BlockPos(pos.x, pos.y, pos.z);
        // like the game: the first call starts breaking, the following ones continue (a block of zero hardness breaks on the first)
        if (mc.interactionManager.isMiningBlock()) mc.interactionManager.tickBlockMining(at, Direction.UP);
        else mc.interactionManager.startMiningBlock(at, Direction.UP);
        p.swingArm();
    }

    @Override
    public void useBlock(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        LocalClientPlayerEntity p = requirePlayer();
        // top face, at the center: the one aimed at to plant or open
        mc.interactionManager.useBlock(p, mc.world, p.inventory.getSelectedItem(), new net.minecraft.util.math.BlockPos(pos.x, pos.y, pos.z),
                Direction.UP, new Vec3d(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5));
        p.swingArm();
    }

    @Override
    public void useEntity(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        LocalClientPlayerEntity p = requirePlayer();
        Entity target = mc.world.getEntity(entityId);
        if (target == null) throw new IllegalArgumentException("entity not found: " + entityId);
        mc.interactionManager.interactEntity(p, target);
    }

    @Override
    public ContainerView container() {
        LocalClientPlayerEntity p = Minecraft.getInstance().player;
        if (p == null || p.menu == null || p.menu == p.playerMenu) return null;
        InventoryMenu menu = p.menu;
        int n = menu.slots.size();
        if (n < 36) return null;
        ItemView[] items = new ItemView[n];
        for (int i = 0; i < n; i++) items[i] = item(menu.slots.get(i).getItem());
        String title = menu instanceof ChestMenu ? ((ChestMenu) menu).getChest().getDisplayName().getString() : "";
        return new ContainerView(title, n - 36, items);
    }

    @Override
    public void clickSlot(int slot, int button, ClickType type) {
        LocalClientPlayerEntity p = requirePlayer();
        if (p.menu == null || p.menu == p.playerMenu) throw new IllegalStateException("no container open");
        Minecraft.getInstance().interactionManager.clickSlot(p.menu.networkId, slot, button, type == ClickType.QUICK_MOVE ? 1 : 0, p);
    }

    @Override
    public void resetWorld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.world == null) throw new IllegalStateException("not in game");
        // the game's "Save and Quit to Title" menu: notify the server, leave the world (also stops the integrated server), title
        mc.world.disconnect();
        mc.setWorld(null);
        mc.openScreen(new TitleScreen());
    }
}
