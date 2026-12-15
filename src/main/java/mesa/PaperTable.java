package mesa;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class PaperTable {
    record Control(int seat, TableAction action, int cardIndex) {
        Control(int seat, TableAction action) {
            this(seat, action, -1);
        }
    }
    private final Plugin plugin;
    final Location origin;
    private final List<Entity> fixtures = new ArrayList<>(), pile = new ArrayList<>();
    private final Map<UUID, Control> controls = new HashMap<>();
    private final Map<UUID, Hand> hands = new HashMap<>();
    private TextDisplay banner;
    private List<Game.Card> faces = List.of();
    private int count = -1;
    private String status = "";
    private record Hand(int seat, List<Game.Card> cards, Set<Integer> marked, List<Entity> entities) {}

    PaperTable(Plugin plugin, Location origin) {
        this.plugin = plugin;
        // Copia la posición para que la mesa y sus zonas de clic no cambien aunque el jugador mire a otro lado.
        this.origin = new Location(origin.getWorld(), origin.getX(), origin.getY(), origin.getZ());
    }
    Control control(UUID id) { return controls.get(id); }
    boolean loaded() {
        World world = origin.getWorld();
        int x = origin.getBlockX(), z = origin.getBlockZ();
        for (int dx : new int[]{-2, 2}) for (int dz : new int[]{-2, 2}) {
            if (!world.isChunkLoaded((x + dx) >> 4, (z + dz) >> 4)) return false;
        }
        return true;
    }
    boolean near(Player player) {
        return player.getWorld().equals(origin.getWorld()) && player.getLocation().distanceSquared(origin) <= 36;
    }
    static float x(int seat, float x, float z) {
        return switch (seat) {
            case 0 -> x;
            case 1 -> z;
            case 2 -> -x;
            default -> -z;
        };
    }
    static float z(int seat, float x, float z) {
        return switch (seat) {
            case 0 -> z;
            case 1 -> -x;
            case 2 -> -z;
            default -> x;
        };
    }
    private static final float HAND_DEPTH = 1.27f, HAND_HEIGHT = 1.14f;
    private static final float ACTION_DEPTH = .87f, ACTION_SPACING = .44f;
    private static float cardX(int i) { return (i - 2) * .31f; }

    int nearest(Player player, Collection<Integer> occupied) {
        int closest = -1;
        double best = Double.POSITIVE_INFINITY;
        for (int seat = 0; seat < 4; seat++) {
            if (occupied.contains(seat)) continue;
            double distance = player.getLocation().distanceSquared(at(x(seat, 0, 2), 0, z(seat, 0, 2)));
            if (distance < best) { best = distance; closest = seat; }
        }
        return closest;
    }

    void update(String text, int newCount, List<Game.Card> newFaces) {
        if (!loaded()) { clear(); return; }
        if (banner == null || fixtures.stream().anyMatch(e -> !e.isValid())) { clear(); build(); }
        if (!status.equals(text)) { banner.text(Component.text(text)); status = text; }
        if (count == newCount && faces.equals(newFaces)) return;
        remove(pile);
        for (int i = 0; i < newCount; i++) {
            float cx = (i - (newCount - 1) / 2f) * .41f;
            Game.Card face = newFaces.isEmpty() ? null : newFaces.get(i);
            card(pile, cx, 1.11f, -.26f, 0, face, false, null);
            if (face != null) label(pile, face.label, cx, 1.28f, -.26f, .34f, null);
        }
        count = newCount;
        faces = List.copyOf(newFaces);
    }

    void hand(Player player, int seat, List<Game.Card> cards, Set<Integer> marked) {
        Hand old = hands.get(player.getUniqueId());
        if (old != null && old.seat() == seat && old.cards().equals(cards) && old.marked().equals(marked)
            && old.entities().stream().allMatch(Entity::isValid)) return;
        hide(player.getUniqueId());
        if (cards.isEmpty() || !loaded() || banner == null) return;
        List<Entity> entities = new ArrayList<>();
        for (int i = 0; i < cards.size(); i++) {
            float cx = x(seat, cardX(i), HAND_DEPTH), cz = z(seat, cardX(i), HAND_DEPTH);
            boolean selected = marked.contains(i);
            Game.Card face = cards.get(i);
            card(entities, cx, HAND_HEIGHT, cz, seat, face, selected, player);
            ItemDisplay back = card(entities, cx, HAND_HEIGHT, cz, seat, null, false, null);
            player.hideEntity(plugin, back);
            label(entities, (selected ? "✓ " : "") + face.label, cx, 1.31f, cz, .22f, player);
        }
        hands.put(player.getUniqueId(), new Hand(seat, List.copyOf(cards), Set.copyOf(marked), entities));
    }

    void hide(UUID id) {
        Hand hand = hands.remove(id);
        if (hand != null) remove(hand.entities());
    }

    void clear() {
        hands.values().forEach(hand -> remove(hand.entities()));
        hands.clear();
        remove(fixtures); remove(pile); controls.clear();
        banner = null; status = ""; count = -1; faces = List.of();
    }

    private void build() {
        box(fixtures, Material.POLISHED_BLACKSTONE, -1.7f, .73f, -1.7f, 3.4f, .10f, 3.4f);
        box(fixtures, Material.DARK_OAK_PLANKS, -1.73f, .83f, -1.73f, 3.46f, .15f, 3.46f);
        box(fixtures, Material.WAXED_CUT_COPPER, -1.68f, .98f, -1.68f, 3.36f, .028f, 3.36f);
        box(fixtures, Material.CYAN_WOOL, -1.62f, 1.008f, -1.62f, 3.24f, .011f, 3.24f);
        for (int sx:new int[]{-1, 1}) for (int sz:new int[]{-1, 1}) {
            box(fixtures, Material.POLISHED_BLACKSTONE, sx * 1.4f - .14f, 0, sz * 1.4f - .14f, .28f, .12f, .28f);
            box(fixtures, Material.STRIPPED_DARK_OAK_WOOD, sx * 1.4f - .10f, .12f, sz * 1.4f - .10f, .20f, .61f, .20f);
        }
        for (int i = 0; i < 3; i++) card(fixtures, .45f, 1.04f + i * .026f, .38f, 0, null, false, null);
        for (int seat = 0; seat < 4; seat++) {
            tile(seat, TableAction.JOIN, 0f, 1.64f, "Puesto " + (seat + 1), Material.WAXED_CUT_COPPER);
            for (int i = 0; i < 5; i++) {
                float cx = x(seat, cardX(i), HAND_DEPTH), cz = z(seat, cardX(i), HAND_DEPTH);
                hit(new Control(seat, TableAction.SELECT_CARD, i), cx, cz, .30f);
            }
            tile(seat, TableAction.PLAY, -ACTION_SPACING, ACTION_DEPTH, "Jugar", Material.GREEN_CONCRETE);
            tile(seat, TableAction.ACCUSE, 0f, ACTION_DEPTH, "Acusar", Material.RED_CONCRETE);
            tile(seat, TableAction.LEAVE, ACTION_SPACING, ACTION_DEPTH, "Salir", Material.GRAY_CONCRETE);
        }
        tile(-1, TableAction.START, 0f, .32f, "INICIAR", Material.GOLD_BLOCK);
        banner = label(fixtures, "", 0, 1.85f, 0, .46f, null);
    }

    private void tile(int seat, TableAction action, float cx, float cz, String text, Material block) {
        int orientation = Math.max(0, seat);
        float wx = x(orientation, cx, cz), wz = z(orientation, cx, cz);
        float size = action == TableAction.START ? .52f : .38f;
        float height = action == TableAction.START ? .17f : .045f;
        box(fixtures, block, wx - size / 2, 1.02f, wz - size / 2, size, height, size);
        boolean actionButton = action == TableAction.PLAY || action == TableAction.ACCUSE || action == TableAction.LEAVE;
        float labelHeight = action == TableAction.START ? 1.39f : actionButton ? 1.47f : 1.24f;
        float labelScale = action == TableAction.START ? .48f : actionButton ? .27f : .35f;
        label(fixtures, text, wx, labelHeight, wz, labelScale, null);
        hit(new Control(seat, action), wx, wz, size + .025f);
    }
    private void hit(Control control, float x, float z, float size) {
        Interaction hit = origin.getWorld().spawn(at(x, 1.045f, z), Interaction.class, e -> {
            e.setPersistent(false); e.setInteractionWidth(size); e.setInteractionHeight(size > .30f ? .31f : .27f); e.setResponsive(true);
        });
        fixtures.add(hit); controls.put(hit.getUniqueId(), control);
    }
    private Location at(float x, float y, float z) { return origin.clone().add(x, y, z); }
    private static void remove(List<Entity> entries) { entries.forEach(Entity::remove); entries.clear(); }
    private void box(List<Entity> list, Material material, float x, float y, float z, float w, float h, float d) {
        list.add(origin.getWorld().spawn(origin, BlockDisplay.class, e -> {
            e.setPersistent(false); e.setBlock(material.createBlockData());
            e.setTransformation(new Transformation(new Vector3f(x, y, z), new Quaternionf(), new Vector3f(w, h, d), new Quaternionf()));
        }));
    }
    private TextDisplay label(List<Entity> list, String text, float x, float y, float z, float scale, Player owner) {
        TextDisplay entity = origin.getWorld().spawn(at(x, y, z), TextDisplay.class, e -> {
            e.setPersistent(false);
            if (owner != null) e.setVisibleByDefault(false);
            e.text(Component.text(text)); e.setBillboard(Display.Billboard.CENTER); e.setShadowed(true);
            e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale), new Quaternionf()));
        });
        if (owner != null) owner.showEntity(plugin, entity);
        list.add(entity); return entity;
    }

    static ItemStack art(Game.Card face, boolean selected) {
        ItemStack item = new ItemStack(Material.PAPER);
        item.editMeta(meta -> {
            var data = meta.getCustomModelDataComponent();
            data.setStrings(List.of(face == null ? "mentirosos_back" : "mentirosos_" + face.name().toLowerCase(Locale.ROOT)));
            meta.setCustomModelDataComponent(data);
            if (selected) meta.setEnchantmentGlintOverride(true);
            if (face != null) meta.displayName(Component.text(face.label));
        });
        return item;
    }
    private ItemDisplay card(List<Entity> list, float x, float y, float z, int seat, Game.Card face, boolean selected, Player owner) {
        ItemDisplay entity = origin.getWorld().spawn(at(x, y, z), ItemDisplay.class, e -> {
            e.setPersistent(false);
            if (owner != null) e.setVisibleByDefault(false);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setItemStack(art(face, selected));
            e.setTransformation(new Transformation(new Vector3f(),
                new Quaternionf().rotationY((float)(seat * Math.PI / 2)).rotateX((float)(-Math.PI / 2)),
                new Vector3f(.29f), new Quaternionf()));
        });
        if (owner != null) owner.showEntity(plugin, entity);
        list.add(entity);
        return entity;
    }
}
