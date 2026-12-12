package skidded.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import skidded.core.math.BlockPos;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;
import skidded.core.module.BlockView;
import skidded.core.module.Capability;
import skidded.core.module.ClickType;
import skidded.core.module.ContainerView;
import skidded.core.module.Dimension;
import skidded.core.module.EntityView;
import skidded.core.module.Host;
import skidded.core.module.ItemView;
import skidded.core.module.Key;
import skidded.core.module.PlayerView;
import skidded.core.net.PacketPort;
import skidded.core.net.PlayerAction;

/** Un hôte de test : un monde réglable à la main, et le journal de tout ce que les modules lui demandent. */
final class FakeHost implements Host {
    String version;
    Set<Capability> capabilities = EnumSet.allOf(Capability.class);
    long nanos;
    boolean inWorld = true;
    PlayerView player = player(0, 64, 0, 0, 0);
    List<EntityView> entities = new ArrayList<EntityView>();
    Map<BlockPos, BlockView> blocks = new HashMap<BlockPos, BlockView>();
    /** Si non null : un bloc absent de blocks est de la pierre jusqu'a cette hauteur (comprise), de l'air au-dessus. */
    Integer floor;
    EntityView crosshairEntity;
    BlockPos crosshairBlock;
    int latency = 40;
    ContainerView container;
    /** Si vrai, clickSlot modifie le conteneur (et le curseur) comme le jeu ; sinon il se contente de noter le clic. */
    boolean simulateClicks;
    ItemView cursor = ItemView.EMPTY;
    final Map<Key, Boolean> down = new HashMap<Key, Boolean>();
    /** Les touches du clavier (noms de Keys) tenues en ce moment. */
    final java.util.Set<String> keysDown = new java.util.HashSet<String>();
    /** Si non null, isKeyDown le leve (un hote dont le clavier est indisponible). */
    RuntimeException keyFault;
    final List<String> printed = new ArrayList<String>();
    final List<String> actions = new ArrayList<String>();

    FakeHost(String version) {
        this.version = version;
    }

    static ItemView[] hotbar(String... ids) {
        ItemView[] bar = new ItemView[9];
        for (int i = 0; i < 9; i++) bar[i] = i < ids.length && !ids[i].isEmpty() ? new ItemView(ids[i], 1) : ItemView.EMPTY;
        return bar;
    }

    static PlayerView player(double x, double y, double z, double yaw, double pitch) {
        return new PlayerView(new Vec3(x, y, z), Rotation.of(yaw, pitch), Vec3.ZERO, true, false, false, false, 20, 20, 1.62, 0,
                Dimension.OVERWORLD, hotbar());
    }

    static EntityView entity(int id, skidded.core.module.EntityKind kind, double x, double y, double z) {
        return new EntityView(id, kind, new Vec3(x, y, z), Vec3.ZERO, 0.6, 1.8, 20, 0, false, false, false, "e" + id);
    }

    boolean did(String action) {
        return actions.contains(action);
    }

    int count(String prefix) {
        int n = 0;
        for (String a : actions) {
            if (a.startsWith(prefix)) n++;
        }
        return n;
    }

    @Override
    public String mcVersion() {
        return version;
    }

    @Override
    public Set<Capability> capabilities() {
        return capabilities;
    }

    @Override
    public long nanos() {
        return nanos;
    }

    @Override
    public boolean inWorld() {
        return inWorld;
    }

    @Override
    public PlayerView player() {
        return inWorld ? player : null;
    }

    @Override
    public List<EntityView> entities() {
        return inWorld ? entities : new ArrayList<EntityView>();
    }

    @Override
    public BlockView block(BlockPos pos) {
        if (!inWorld) return null;
        BlockView b = blocks.get(pos);
        if (b != null || floor == null) return b;
        return new BlockView(pos.y <= floor ? "stone" : "air", 0);
    }

    @Override
    public EntityView crosshairEntity() {
        return crosshairEntity;
    }

    @Override
    public BlockPos crosshairBlock() {
        return crosshairBlock;
    }

    @Override
    public int latencyMillis() {
        return latency;
    }

    @Override
    public PacketPort packets() {
        return new PacketPort() {
            @Override
            public boolean isConnected() {
                return inWorld;
            }

            @Override
            public void sendChat(String message) {
                actions.add("chat " + message);
            }

            @Override
            public void sendAction(PlayerAction action) {
                actions.add("action " + action);
            }
        };
    }

    @Override
    public void print(String line) {
        printed.add(line);
    }

    @Override
    public boolean isDown(Key key) {
        Boolean b = down.get(key);
        return b != null && b;
    }

    @Override
    public boolean isKeyDown(String name) {
        if (keyFault != null) throw keyFault;
        return keysDown.contains(name);
    }

    @Override
    public void click(Key key) {
        actions.add("click " + key);
    }

    @Override
    public void hold(Key key, boolean pressed) {
        down.put(key, pressed);
        actions.add("hold " + key + " " + pressed);
    }

    @Override
    public void selectSlot(int slot) {
        actions.add("slot " + slot);
        if (player != null) {
            player = new PlayerView(player.pos, player.rotation, player.velocity, player.onGround, player.inWater, player.sprinting, player.sneaking,
                    player.health, player.food, player.eyeHeight, slot, player.dimension, hotbarOf(player));
        }
    }

    private static ItemView[] hotbarOf(PlayerView p) {
        ItemView[] bar = new ItemView[9];
        for (int i = 0; i < 9; i++) bar[i] = p.hotbar(i);
        return bar;
    }

    @Override
    public void setRotation(double yaw, double pitch) {
        actions.add("rotation " + yaw + " " + pitch);
        if (player != null) {
            player = new PlayerView(player.pos, Rotation.of(yaw, pitch), player.velocity, player.onGround, player.inWater, player.sprinting, player.sneaking,
                    player.health, player.food, player.eyeHeight, player.selectedSlot, player.dimension, hotbarOf(player));
        }
    }

    @Override
    public void attack(int entityId) {
        actions.add("attack " + entityId);
    }

    @Override
    public void breakBlock(BlockPos pos) {
        actions.add("break " + pos.x + "," + pos.y + "," + pos.z);
    }

    @Override
    public void useBlock(BlockPos pos) {
        actions.add("useBlock " + pos.x + "," + pos.y + "," + pos.z);
    }

    @Override
    public void useEntity(int entityId) {
        actions.add("useEntity " + entityId);
    }

    @Override
    public ContainerView container() {
        return container;
    }

    @Override
    public void clickSlot(int slot, int button, ClickType type) {
        actions.add("clickSlot " + slot + " " + button + " " + type);
        if (!simulateClicks || container == null) return;
        ItemView[] items = new ItemView[container.size()];
        for (int i = 0; i < items.length; i++) items[i] = container.slot(i);
        ItemView in = items[slot];
        if (type == ClickType.PICKUP) {   // comme le jeu : prendre, poser, fusionner deux piles du meme objet, ou echanger
            if (cursor.isEmpty()) {
                cursor = in;
                items[slot] = ItemView.EMPTY;
            } else if (in.isEmpty()) {
                items[slot] = cursor;
                cursor = ItemView.EMPTY;
            } else if (in.id.equals(cursor.id)) {
                items[slot] = new ItemView(in.id, in.count + cursor.count);
                cursor = ItemView.EMPTY;
            } else {
                items[slot] = cursor;
                cursor = in;
            }
        } else if (!in.isEmpty()) {   // deplacement rapide : vers la premiere case libre de l'autre moitie (conteneur <-> inventaire)
            boolean fromContainer = slot < container.containerSlots;
            for (int i = fromContainer ? container.containerSlots : 0, end = fromContainer ? items.length : container.containerSlots; i < end; i++) {
                if (items[i].isEmpty()) {
                    items[i] = in;
                    items[slot] = ItemView.EMPTY;
                    break;
                }
            }
        }
        container = new ContainerView(container.title, container.containerSlots, items);
    }

    @Override
    public void resetWorld() {
        actions.add("reset");
    }
}
