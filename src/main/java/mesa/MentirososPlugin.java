package mesa;

import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

public final class MentirososPlugin extends JavaPlugin implements Listener {
    static final String PERMISSION = "mentirosos.jugar";
    private static final long TURN_SECONDS = 60;

    private final HandMenu handMenu = new HandMenu(this);
    private final Map<UUID, String> names = new HashMap<>();
    private Game table;
    private PaperTable model;
    private final Map<UUID, Integer> seats = new HashMap<>();
    private final Map<UUID, Selection> selections = new HashMap<>();
    private final Map<UUID, TableClick> lastClicks = new HashMap<>();
    private record TableClick(UUID target, long time) {}
    private record Selection(long revision, Set<Integer> cards) {}
    private List<Game.Card> reveal = List.of();
    private long revealUntil;
    private String result = "";

    Set<Integer> selected(UUID id) {
        Selection existing = selections.get(id);
        if (existing == null || existing.revision() != table.revision()) {
            existing = new Selection(table.revision(), new LinkedHashSet<>());
            selections.put(id, existing);
        }
        return existing.cards();
    }

    private boolean revealing() { return !reveal.isEmpty() && System.nanoTime() - revealUntil < 0; }

    private void buildTable(Location origin) {
        table = new Game(new SecureRandom());
        model = new PaperTable(this, origin);
    }

    private void loadTable() {
        String worldName = getConfig().getString("mesa.mundo");
        if (worldName == null) return;
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            getLogger().warning("No se encontró el mundo de la mesa: " + worldName);
            return;
        }
        buildTable(new Location(world, getConfig().getDouble("mesa.x"),
            getConfig().getDouble("mesa.y"), getConfig().getDouble("mesa.z")));
    }

    private void place(Player player) {
        if (model != null) throw new IllegalArgumentException("Ya hay una mesa. Usa /mentirosos retirar para cambiarla.");
        Location origin = player.getLocation().toBlockLocation().add(.5, 0, .5);
        var direction = player.getFacing();
        origin.add(direction.getModX() * 3, 0, direction.getModZ() * 3);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            if (!origin.clone().add(x, 0, z).getBlock().isEmpty()
                || !origin.clone().add(x, 1, z).getBlock().isEmpty()) {
                throw new IllegalArgumentException("Despeja un espacio de 5 × 5 y dos bloques de alto.");
            }
        }
        buildTable(origin);
        getConfig().set("mesa.mundo", origin.getWorld().getName());
        getConfig().set("mesa.x", origin.getX());
        getConfig().set("mesa.y", origin.getY());
        getConfig().set("mesa.z", origin.getZ());
        saveConfig();
        tick();
        tell(player, "Mesa colocada. Haz clic derecho en un puesto para unirte.");
    }

    private void clearTable() {
        if (model != null) model.clear();
        if (table != null) {
            for (UUID id : table.members()) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) handMenu.close(player);
            }
        }
        model = null;
        table = null;
        names.clear();
        selections.clear();
        lastClicks.clear();
        seats.clear();
        reveal = List.of();
    }

    private void tick() {
        checkTimeout();
        if (model == null) return;
        boolean showing = revealing();
        if (!showing && !reveal.isEmpty()) reveal = List.of();
        String status = "La Mesa de los Mentirosos · " + table.members().size() + "/4";
        if (table.running()) {
            String lives = String.join("  ·  ", table.members().stream()
                .map(id -> name(id) + " ♥" + table.lives(id)).toList());
            status = "Turno de " + name(table.turn()) + " · " + table.target().label + "\n" + lives;
        }
        model.update(showing ? result : status, showing ? reveal.size() : table.previousCount(), showing ? reveal : List.of());
        for (UUID id : table.members()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.hasPermission(PERMISSION) && table.running() && !showing && model.near(player)) {
                model.hand(player, seats.get(id), table.hand(id), selected(id));
            } else {
                model.hide(id);
            }
        }
    }

    private void start(UUID id) {
        requireMember(id);
        if (revealing()) throw new IllegalArgumentException("Espera a que termine la revelación.");
        table.start(id);
        beginTurn();
        announceRound();
        handMenu.refresh(table);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTablePreciseClick(PlayerInteractAtEntityEvent event) {
        onTableClick(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTableClick(PlayerInteractEntityEvent event) {
        if (model == null || !(event.getRightClicked() instanceof Interaction)) return;
        PaperTable.Control control = model.control(event.getRightClicked().getUniqueId());
        if (control == null) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || !model.near(player) || !player.hasPermission(PERMISSION)
            || player.getGameMode() == GameMode.SPECTATOR) return;
        UUID id = player.getUniqueId();
        UUID target = event.getRightClicked().getUniqueId();
        long now = System.nanoTime();
        TableClick last = lastClicks.get(id);
        if (last != null && target.equals(last.target()) && now - last.time() < 120_000_000L) return;
        lastClicks.put(id, new TableClick(target, now));
        try {
            runControl(player, control);
        } catch (IllegalArgumentException error) {
            tell(player, error.getMessage());
        } catch (IllegalStateException error) {
            recover(error);
        }
    }

    private void runControl(Player player, PaperTable.Control control) {
        UUID id = player.getUniqueId();
        if (!table.contains(id)) {
            if (control.seat() >= 0) join(player, control.seat());
            return;
        }
        if (control.action() == TableAction.START) {
            start(id);
            return;
        }
        if (control.seat() != seats.get(id)) return;
        if (control.action() == TableAction.LEAVE) {
            leaveTable(player);
            return;
        }
        if (control.action() != TableAction.JOIN) act(player, control.action(), control.cardIndex());
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (model != null) model.hide(event.getPlayer().getUniqueId());
    }
    private long deadline;

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(handMenu, this);
        loadTable();
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1L, 2L);
    }

    @Override
    public void onDisable() {
        clearTable();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Usa /mentirosos desde Minecraft.");
            return true;
        }
        if (!player.hasPermission(PERMISSION) && !player.hasPermission("mentirosos.admin")) {
            tell(player, "No tienes permiso para usar esta mesa.");
            return true;
        }
        if (args.length > 1) {
            help(player);
            return true;
        }
        UUID id = player.getUniqueId();
        String action = args.length == 0 ? "mesa" : args[0].toLowerCase(Locale.ROOT);
        if (!action.equals("crear") && !action.equals("retirar") && !action.equals("ayuda")
            && !player.hasPermission(PERMISSION)) {
            tell(player, "No tienes permiso para jugar.");
            return true;
        }
        try {
            switch (action) {
                case "crear" -> {
                    requireAdmin(player);
                    place(player);
                }
                case "retirar" -> {
                    requireAdmin(player);
                    removeTable(player);
                }
                case "unir" -> {
                    if (model == null || !model.near(player)) {
                        throw new IllegalArgumentException("Acércate a la mesa para unirte.");
                    }
                    join(player, model.nearest(player, seats.values()));
                }
                case "iniciar" -> start(id);
                case "salir" -> {
                    requireMember(id);
                    leaveTable(player);
                }
                case "mesa" -> {
                    requireMember(id);
                    if (!model.near(player)) throw new IllegalArgumentException("Acércate a la mesa.");
                    handMenu.open(player, table);
                }
                default -> help(player);
            }
        } catch (IllegalArgumentException e) {
            tell(player, e.getMessage());
        } catch (IllegalStateException e) {
            recover(e);
        }
        return true;
    }

    private void removeTable(Player player) {
        if (table != null && table.running()) throw new IllegalArgumentException("Espera a que termine la partida.");
        clearTable();
        getConfig().set("mesa", null);
        saveConfig();
        tell(player, "Mesa retirada.");
    }

    private void leaveTable(Player player) {
        depart(player.getUniqueId(), "abandonó la mesa.");
        handMenu.close(player);
        tell(player, "Saliste de la mesa.");
    }

    private void help(Player player) {
        tell(player, "/mentirosos unir | iniciar | salir | ayuda");
        tell(player, "Clic derecho en un puesto para jugar. /mentirosos abre tu inventario de cartas.");
        if (player.hasPermission("mentirosos.admin")) tell(player, "/mentirosos crear | retirar");
    }

    private static void requireAdmin(Player player) {
        if (!player.hasPermission("mentirosos.admin")) throw new IllegalArgumentException("Acción reservada al administrador.");
    }

    private void join(Player player, int seat) {
        if (seat < 0 || seats.containsValue(seat)) throw new IllegalArgumentException("Ese puesto está ocupado.");
        UUID id = player.getUniqueId();
        table.join(id);
        seats.put(id, seat);
        names.put(id, player.getName());
        announce(name(id) + " se unió al puesto " + (seat + 1) + " (" + table.members().size() + "/4).",
            Sound.UI_BUTTON_CLICK);
        handMenu.refresh(table);
    }

    private void requireMember(UUID id) {
        if (table == null || !table.contains(id)) {
            throw new IllegalArgumentException("Primero crea una mesa o únete con /mentirosos unir.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastClicks.remove(event.getPlayer().getUniqueId());
        depart(event.getPlayer().getUniqueId(), "se desconectó.");
    }

    private void depart(UUID id, String reason) {
        if (table == null || !table.contains(id)) return;
        String previousHost = name(table.host());
        String leaving = name(id);
        long revision = table.revision();
        try {
            table.leave(id);
            model.hide(id);
            seats.remove(id);
            selections.remove(id);
            names.remove(id);
            if (table.members().isEmpty()) {
                table.reset();
                reveal = List.of();
                return;
            }
            announce(leaving + " " + reason, Sound.UI_BUTTON_CLICK);
            if (!previousHost.equals(name(table.host()))) {
                announce(name(table.host()) + " dirige ahora la mesa.", Sound.UI_BUTTON_CLICK);
            }
            if (finishIfNeeded()) return;
            if (table.revision() != revision) {
                beginTurn();
                announceRound();
            }
            handMenu.refresh(table);
        } catch (IllegalStateException e) {
            names.remove(id);
            recover(e);
        }
    }

    private boolean finishIfNeeded() {
        if (!table.running() || table.activeCount() > 1) return false;
        UUID winner = table.winner();
        announce(winner == null ? "La partida terminó sin ganador." : "¡Ganó " + name(winner) + "!",
            Sound.ENTITY_PLAYER_LEVELUP);
        table.reset();
        announce("La mesa está lista para otra partida. Usa /mentirosos iniciar.", Sound.UI_BUTTON_CLICK);
        handMenu.refresh(table);
        return true;
    }

    private void beginTurn() {
        long now = System.nanoTime();
        deadline = now + TimeUnit.SECONDS.toNanos(TURN_SECONDS) + (revealing() ? Math.max(0, revealUntil - now) : 0);
    }

    private void checkTimeout() {
        if (table == null || !table.running() || System.nanoTime() - deadline < 0) return;
        UUID id = table.turn();
        Player player = Bukkit.getPlayer(id);
        depart(id, "salió de la partida por agotar sus 60 segundos.");
        if (player != null) {
            handMenu.close(player);
            tell(player, "Se agotó tu turno. Puedes unirte otra vez cuando termine la partida.");
        }
    }

    private void announceRound() {
        announce("Nueva ronda. Objetivo: " + table.target().label + ".", Sound.BLOCK_NOTE_BLOCK_PLING);
        announceTurn();
    }

    private void announceTurn() {
        UUID next = table.turn();
        announce("Turno de " + name(next) + " (60 s).", Sound.UI_BUTTON_CLICK);

    }

    private void announce(String message, Sound sound) {
        for (UUID id : table.members()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                tell(player, message);
                player.playSound(player.getLocation(), sound, 0.65f, 1f);
            }
        }
    }

    String name(UUID id) { return names.getOrDefault(id, "—"); }

    private void tell(Player player, String message) {
        player.sendMessage(Component.text("[Mentirosos] ", NamedTextColor.GOLD)
            .append(Component.text(message, NamedTextColor.WHITE)));
    }

    private void recover(IllegalStateException error) {
        getLogger().warning(error.getMessage());
        announce("El reparto falló. La mesa volvió a la sala de espera.", Sound.UI_BUTTON_CLICK);
        handMenu.refresh(table);
    }

    Game currentGame() { return table; }

    boolean nearTable(Player player) { return model.near(player); }

    void menuAction(Player player, TableAction action, int cardIndex) {
        try {
            act(player, action, cardIndex);
        } catch (IllegalArgumentException e) {
            tell(player, e.getMessage());
        } catch (IllegalStateException e) {
            recover(e);
        }
    }

    private void act(Player player, TableAction action, int cardIndex) {
        UUID id = player.getUniqueId();
        if (revealing() || !table.running() || !id.equals(table.turn()) || System.nanoTime() - deadline >= 0) return;
        Set<Integer> cards = selected(id);
        if (action == TableAction.PLAY) {
            playSelectedCards(id, cards);
        } else if (action == TableAction.ACCUSE) {
            revealAccusation(id);
        } else if (action == TableAction.SELECT_CARD && cardIndex >= 0 && cardIndex < table.hand(id).size()) {
            if (!cards.remove(cardIndex)) {
                if (cards.size() >= Game.MAX_CARDS_PER_PLAY) {
                    throw new IllegalArgumentException(Game.CARD_SELECTION_PROMPT + ".");
                }
                cards.add(cardIndex);
            }
        }
        handMenu.refresh(table);
    }

    private void playSelectedCards(UUID id, Set<Integer> cards) {
        if (cards.isEmpty()) throw new IllegalArgumentException(Game.CARD_SELECTION_PROMPT + ".");
        table.play(id, cards);
        announce(name(id) + " puso " + table.previousCount() + " carta(s) boca abajo.", Sound.ITEM_BOOK_PAGE_TURN);
        beginTurn();
        announceTurn();
    }

    private void revealAccusation(UUID id) {
        UUID accused = table.previousPlayer();
        Game.Verdict verdict = table.accuse(id);
        reveal = verdict.revealed();
        revealUntil = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        result = verdict.liar() == null ? "Jugada válida" : "¡Era mentira!";
        List<String> faces = reveal.stream().map(card -> card.label).toList();
        announce(name(id) + " acusó a " + name(accused) + ". Cartas: " + String.join(", ", faces) + ".",
            Sound.ITEM_BOOK_PAGE_TURN);
        announce(result + ". " + name(verdict.penalized()) + " perdió una vida ("
            + table.lives(verdict.penalized()) + " restantes).", Sound.BLOCK_NOTE_BLOCK_BASS);
        for (UUID member : table.members()) {
            Player viewer = Bukkit.getPlayer(member);
            if (viewer != null) handMenu.close(viewer);
        }
        if (!finishIfNeeded()) {
            beginTurn();
            announceRound();
        }
    }

}
