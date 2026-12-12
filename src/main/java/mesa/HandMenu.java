package mesa;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

final class HandMenu implements Listener {
    private static final int FIRST_CARD = 10;
    private static final int PLAY = 30;
    private static final int ACCUSE = 32;
    private final MentirososPlugin plugin;

    HandMenu(MentirososPlugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        Menu menu = menuOf(event.getView().getTopInventory());
        if (menu == null) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getClick() != ClickType.LEFT) return;
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= menu.inventory.getSize()) return;
        long revision = menu.revision;
        Bukkit.getScheduler().runTask(plugin, () -> handleClick(player, menu, revision, raw));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (menuOf(event.getView().getTopInventory()) != null) event.setCancelled(true);
    }

    private void handleClick(Player player, Menu menu, long revision, int slot) {
        Game table = plugin.currentGame();
        UUID id = player.getUniqueId();
        if (!player.isOnline() || !player.hasPermission(MentirososPlugin.PERMISSION) || !id.equals(menu.owner)
            || player.getOpenInventory().getTopInventory() != menu.inventory
            || table == null || table != menu.game || table.revision() != revision
            || !plugin.nearTable(player)) return;
        if (slot >= FIRST_CARD && slot < FIRST_CARD + 5) {
            plugin.menuAction(player, TableAction.SELECT_CARD, slot - FIRST_CARD);
        } else if (slot == PLAY) {
            plugin.menuAction(player, TableAction.PLAY, -1);
        } else if (slot == ACCUSE) {
            plugin.menuAction(player, TableAction.ACCUSE, -1);
        }
    }

    void open(Player player, Game table) {
        Menu menu = new Menu(table, player.getUniqueId());
        render(menu);
        player.openInventory(menu.inventory);
    }

    void refresh(Game table) {
        for (UUID id : table.members()) {
            Player player = Bukkit.getPlayer(id);
            if (player == null) continue;
            Menu menu = menuOf(player.getOpenInventory().getTopInventory());
            if (menu != null && menu.game == table && menu.owner.equals(id)) render(menu);
        }
    }

    void close(Player player) {
        if (menuOf(player.getOpenInventory().getTopInventory()) != null) player.closeInventory();
    }

    private static Menu menuOf(Inventory inventory) {
        return inventory.getHolder() instanceof Menu menu ? menu : null;
    }

    private void render(Menu menu) {
        Game table = menu.game;
        if (menu.revision != table.revision()) {
            menu.revision = table.revision();
        }
        Inventory view = menu.inventory;
        view.clear();
        int seat = 1;
        for (UUID id : table.members()) {
            int lives = table.lives(id);
            view.setItem(seat++, icon(lives == 0 ? Material.GRAY_DYE : Material.RED_DYE,
                plugin.name(id) + (table.running() ? " · " + lives + " vidas" : ""),
                NamedTextColor.WHITE, id.equals(table.host()) ? "Dirige la mesa" : null));
        }
        if (!table.running()) {
            view.setItem(22, icon(Material.CLOCK, "Sala de espera", NamedTextColor.GOLD,
                "El anfitrión inicia con /mentirosos iniciar (2–4 jugadores)."));
            return;
        }
        boolean ownTurn = menu.owner.equals(table.turn());
        view.setItem(6, icon(Material.COMPASS, "Turno de " + plugin.name(table.turn()), NamedTextColor.YELLOW, null));
        view.setItem(7, icon(Material.TARGET, "Objetivo: " + table.target().label, NamedTextColor.GOLD, null));
        if (table.previousPlayer() != null) {
            view.setItem(8, icon(Material.BOOK, "Última jugada", NamedTextColor.WHITE,
                plugin.name(table.previousPlayer()) + " · " + table.previousCount() + " carta(s) boca abajo"));
        }
        List<Game.Card> hand = table.hand(menu.owner);
        for (int i = 0; i < hand.size(); i++) {
            boolean selected = plugin.selected(menu.owner).contains(i);
            view.setItem(FIRST_CARD + i, PaperTable.art(hand.get(i), selected));
        }
        if (table.lives(menu.owner) == 0) {
            view.setItem(22, icon(Material.GRAY_DYE, "Estás fuera de la partida", NamedTextColor.GRAY, null));
        }
        if (ownTurn && !hand.isEmpty()) {
            view.setItem(PLAY, icon(Material.LIME_CONCRETE, "Jugar (" + plugin.selected(menu.owner).size() + ")", NamedTextColor.GREEN,
                Game.CARD_SELECTION_PROMPT + " y confirma aquí."));
        }
        if (ownTurn && table.previousPlayer() != null) {
            view.setItem(ACCUSE, icon(Material.RED_CONCRETE, "Acusar", NamedTextColor.RED,
                "Revela las cartas de la última jugada."));
        }
    }

    private static ItemStack icon(Material material, String title, NamedTextColor color, String lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(title, color));
        if (lore != null) meta.lore(List.of(Component.text(lore, NamedTextColor.GRAY)));
        item.setItemMeta(meta);
        return item;
    }

    private static final class Menu implements InventoryHolder {
        final Game game;
        final UUID owner;
        final Inventory inventory;
        long revision = -1;

        Menu(Game game, UUID owner) {
            this.game = game;
            this.owner = owner;
            inventory = Bukkit.createInventory(this, 36, Component.text("La Mesa de los Mentirosos"));
        }

        @Override
        public Inventory getInventory() { return inventory; }
    }
}
