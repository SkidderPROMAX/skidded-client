package skidded.platform.host;

//? if >=1.16 {
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.LocalPlayer;
//? if >=1.20 {
/*import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
*///?} else {
import net.minecraft.core.Registry;
import net.minecraft.network.chat.TextComponent;
//?}
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.entity.projectile.FishingHook;
//? if >=1.21 {
/*import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
*///?} else {
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
//?}
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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
import skidded.core.module.Keys;
import skidded.core.module.PlayerView;
import skidded.core.net.PacketPort;
import skidded.platform.Platform;

// Host of the Mojang-named versions, 1.16 to 1.21 (verified on 1.16.1, 1.16.5, 1.20.4 and 1.21.11: an intermediate version must
// re-pick the thresholds, compilation says so). 1.8.9 (Feather names) has its own file of the same name in versions/1.8.9:
// under 1.8.9, this file is entirely inactive. No Javadoc inside conditional blocks.
// Reads and local display are wired; capabilities() declares only what is.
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
        return mc.player != null && mc.level != null;
    }

    @Override
    public PlayerView player() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        ClientLevel level = mc.level;
        if (p == null || level == null) return null;
        Inventory inventory = inventory(p);
        ItemView[] bar = new ItemView[9];
        for (int i = 0; i < 9; i++) bar[i] = item(inventory.getItem(i));
        return new PlayerView(new Vec3(p.getX(), p.getY(), p.getZ()), rotation(p),
                new Vec3(p.getDeltaMovement().x, p.getDeltaMovement().y, p.getDeltaMovement().z), onGround(p), p.isInWater(), p.isSprinting(),
                p.isShiftKeyDown(), p.getHealth(), p.getFoodData().getFoodLevel(), p.getEyeHeight(), selected(inventory), dimension(level), bar);
    }

    @Override
    public List<EntityView> entities() {
        Minecraft mc = Minecraft.getInstance();
        List<EntityView> views = new ArrayList<EntityView>();
        if (mc.player == null || mc.level == null) return views;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e != mc.player && e.isAlive()) views.add(view(e));
        }
        return views;
    }

    @Override
    public BlockView block(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        BlockState state = mc.level.getBlockState(new net.minecraft.core.BlockPos(pos.x, pos.y, pos.z));
        int age = -1;
        for (Property<?> property : state.getProperties()) {
            Object value = state.getValue(property);
            if (property.getName().equals("age") && value instanceof Integer) age = ((Integer) value).intValue();
        }
        return new BlockView(blockId(state), age);
    }

    @Override
    public EntityView crosshairEntity() {
        Entity e = Minecraft.getInstance().crosshairPickEntity;
        return e == null || !e.isAlive() ? null : view(e);
    }

    @Override
    public BlockPos crosshairBlock() {
        HitResult hit = Minecraft.getInstance().hitResult;
        if (!(hit instanceof BlockHitResult) || hit.getType() != HitResult.Type.BLOCK) return null;
        net.minecraft.core.BlockPos p = ((BlockHitResult) hit).getBlockPos();
        return new BlockPos(p.getX(), p.getY(), p.getZ());
    }

    @Override
    public int latencyMillis() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return -1;
        PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return info == null ? -1 : info.getLatency();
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
        //? if >=1.20 {
        /*Minecraft.getInstance().gui.getChat().addMessage(Component.literal(line));
        *///?} else {
        Minecraft.getInstance().gui.getChat().addMessage(new TextComponent(line));
        //?}
    }

    // --- name differences between versions

    private static Inventory inventory(LocalPlayer p) {
        //? if >=1.20 {
        /*return p.getInventory();
        *///?} else {
        return p.inventory;
        //?}
    }

    private static int selected(Inventory inventory) {
        //? if >=1.21.5 {
        /*return inventory.getSelectedSlot();
        *///?} else {
        return inventory.selected;
        //?}
    }

    private static Rotation rotation(Entity e) {
        //? if >=1.20 {
        /*return Rotation.of(e.getYRot(), e.getXRot());
        *///?} else {
        return Rotation.of(e.yRot, e.xRot);
        //?}
    }

    private static boolean onGround(Entity e) {
        //? if >=1.20 {
        /*return e.onGround();
        *///?} else {
        return e.isOnGround();
        //?}
    }

    private static String blockId(BlockState state) {
        //? if >=1.20 {
        /*return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        *///?} else {
        return Registry.BLOCK.getKey(state.getBlock()).getPath();
        //?}
    }

    private static String itemId(ItemStack stack) {
        //? if >=1.20 {
        /*return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        *///?} else {
        return Registry.ITEM.getKey(stack.getItem()).getPath();
        //?}
    }

    // --- conversions

    private static ItemView item(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ItemView.EMPTY;
        return new ItemView(itemId(stack), stack.getCount());
    }

    private static Dimension dimension(Level level) {
        if (level.dimension() == Level.OVERWORLD) return Dimension.OVERWORLD;
        if (level.dimension() == Level.NETHER) return Dimension.NETHER;
        if (level.dimension() == Level.END) return Dimension.END;
        return Dimension.OTHER;
    }

    private static EntityKind kind(Entity e) {
        if (e instanceof Player) return EntityKind.PLAYER;
        if (e instanceof Sheep) return EntityKind.SHEEP;
        if (e instanceof Animal) return EntityKind.ANIMAL;
        if (e instanceof Enemy) return EntityKind.MONSTER;
        if (e instanceof EyeOfEnder) return EntityKind.EYE_OF_ENDER;
        if (e instanceof ThrownEnderpearl) return EntityKind.ENDER_PEARL;
        if (e instanceof FishingHook) return EntityKind.FISHING_BOBBER;
        if (e instanceof ItemEntity) return EntityKind.ITEM;
        return EntityKind.OTHER;
    }

    private static EntityView view(Entity e) {
        LivingEntity living = e instanceof LivingEntity ? (LivingEntity) e : null;
        boolean baby = living != null && living.isBaby();
        // the client only knows -1 (baby) or 1 (adult) as age since 1.16: an adult on cooldown is fed for nothing, the server keeps the food
        boolean canBreed = e instanceof Animal && !baby && !((Animal) e).isInLove();
        boolean shearable = e instanceof Sheep && !baby && !((Sheep) e).isSheared();
        return new EntityView(e.getId(), kind(e), new Vec3(e.getX(), e.getY(), e.getZ()),
                new Vec3(e.getDeltaMovement().x, e.getDeltaMovement().y, e.getDeltaMovement().z), e.getBbWidth(), e.getBbHeight(),
                living == null ? 0 : living.getHealth(), living == null ? 0 : living.hurtTime, baby, canBreed, shearable, e.getName().getString());
    }

    // --- actions

    private static KeyMapping binding(Key key) {
        Options o = Minecraft.getInstance().options;
        switch (key) {
            case ATTACK:
                return o.keyAttack;
            case USE:
                return o.keyUse;
            case FORWARD:
                return o.keyUp;
            case BACK:
                return o.keyDown;
            case LEFT:
                return o.keyLeft;
            case RIGHT:
                return o.keyRight;
            case JUMP:
                return o.keyJump;
            case SNEAK:
                return o.keyShift;
            case SPRINT:
                return o.keySprint;
            default:
                throw new IllegalArgumentException("unknown key: " + key);
        }
    }

    // the game does not give the key bound to an action: we re-read it by name, which also serves the mouse buttons
    private static InputConstants.Key bound(Key key) {
        return InputConstants.getKey(binding(key).saveString());
    }

    @Override
    public boolean isDown(Key key) {
        // options do not exist yet while the client entrypoint runs (modules restored at startup)
        return Minecraft.getInstance().options != null && binding(key).isDown();
    }

    @Override
    public boolean isKeyDown(String name) {
        Minecraft mc = Minecraft.getInstance();
        // InputConstants.isKeyDown takes the window itself since 1.21.9 (threshold not verified between 1.20.4 and 1.21.11), its handle before
        //? if >=1.21.9 {
        /*return InputConstants.isKeyDown(mc.getWindow(), Keys.glfw(name));
        *///?} else {
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), Keys.glfw(name));
        //?}
    }

    @Override
    public void click(Key key) {
        if (Minecraft.getInstance().options != null) KeyMapping.click(bound(key));
    }

    @Override
    public void hold(Key key, boolean down) {
        if (Minecraft.getInstance().options != null) KeyMapping.set(bound(key), down);
    }

    @Override
    public void selectSlot(int slot) {
        if (slot < 0 || slot > 8) throw new IllegalArgumentException("hotbar slot: 0 to 8, not " + slot);
        //? if >=1.21.5 {
        /*inventory(requirePlayer()).setSelectedSlot(slot);   // the game sends the change to the server on the next tick
        *///?} else {
        inventory(requirePlayer()).selected = slot;   // the game sends the change to the server on the next tick
        //?}
    }

    @Override
    public void setRotation(double yaw, double pitch) {
        LocalPlayer p = requirePlayer();
        // the game's yaw is not wrapped: keep it continuous, or the camera and the hand bob swing by 360 degrees
        //? if >=1.20 {
        /*p.setYRot((float) MathUtil.continuousYaw(p.getYRot(), yaw));
        p.setXRot((float) pitch);
        *///?} else {
        p.yRot = (float) MathUtil.continuousYaw(p.yRot, yaw);
        p.xRot = (float) pitch;
        //?}
    }

    @Override
    public void attack(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = requirePlayer();
        Entity target = mc.level.getEntity(entityId);
        if (target == null) throw new IllegalArgumentException("entity not found: " + entityId);
        mc.gameMode.attack(p, target);   // like the game's click: the attack first, then the swing
        p.swing(InteractionHand.MAIN_HAND);
    }

    private static LocalPlayer requirePlayer() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) throw new IllegalStateException("not in game");
        return mc.player;
    }

    @Override
    public void breakBlock(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = requirePlayer();
        net.minecraft.core.BlockPos at = new net.minecraft.core.BlockPos(pos.x, pos.y, pos.z);
        // like the game: the first call starts breaking, the following ones continue (a block of zero hardness breaks on the first)
        if (mc.gameMode.isDestroying()) mc.gameMode.continueDestroyBlock(at, Direction.UP);
        else mc.gameMode.startDestroyBlock(at, Direction.UP);
        p.swing(InteractionHand.MAIN_HAND);
    }

    @Override
    public void useBlock(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = requirePlayer();
        // top face, at the center: the one aimed at to plant or open
        BlockHitResult hit = new BlockHitResult(new net.minecraft.world.phys.Vec3(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5), Direction.UP,
                new net.minecraft.core.BlockPos(pos.x, pos.y, pos.z), false);
        //? if >=1.20 {
        /*mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
        *///?} else {
        mc.gameMode.useItemOn(p, mc.level, InteractionHand.MAIN_HAND, hit);
        //?}
        p.swing(InteractionHand.MAIN_HAND);
    }

    @Override
    public void useEntity(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = requirePlayer();
        Entity target = mc.level.getEntity(entityId);
        if (target == null) throw new IllegalArgumentException("entity not found: " + entityId);
        mc.gameMode.interact(p, target, InteractionHand.MAIN_HAND);
    }

    @Override
    public ContainerView container() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || p.containerMenu == null || p.containerMenu == p.inventoryMenu) return null;
        AbstractContainerMenu menu = p.containerMenu;
        int n = menu.slots.size();
        if (n < 36) return null;
        ItemView[] items = new ItemView[n];
        for (int i = 0; i < n; i++) items[i] = item(menu.slots.get(i).getItem());
        String title = mc.screen == null ? "" : mc.screen.getTitle().getString();
        return new ContainerView(title, n - 36, items);
    }

    @Override
    public void clickSlot(int slot, int button, ClickType type) {
        LocalPlayer p = requirePlayer();
        if (p.containerMenu == null || p.containerMenu == p.inventoryMenu) throw new IllegalStateException("no container open");
        Minecraft.getInstance().gameMode.handleInventoryMouseClick(p.containerMenu.containerId, slot, button,
                type == ClickType.QUICK_MOVE ? net.minecraft.world.inventory.ClickType.QUICK_MOVE : net.minecraft.world.inventory.ClickType.PICKUP, p);
    }

    @Override
    public void resetWorld() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) throw new IllegalStateException("not in game");
        // the game's "Save and Quit to Title" menu, without the waiting screen: leave the world (also stops the integrated server), title
        //? if >=1.21 {
        /*mc.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
        mc.disconnect(new TitleScreen(), false);
        *///?} else if >=1.20 {
        /*mc.level.disconnect();
        mc.disconnect();
        mc.setScreen(new TitleScreen());
        *///?} else {
        mc.level.disconnect();
        mc.clearLevel();
        mc.setScreen(new TitleScreen());
        //?}
    }
}
//?}
