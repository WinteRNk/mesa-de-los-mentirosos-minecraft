package mesa;

import java.util.*;
import java.util.random.RandomGenerator;

final class Game {
    static final int MAX_CARDS_PER_PLAY = 3;
    static final String CARD_SELECTION_PROMPT = "Selecciona de 1 a " + MAX_CARDS_PER_PLAY + " cartas";
    enum Card {
        KING("Rey"), QUEEN("Reina"), ACE("As"), JOKER("Comodín");
        final String label;
        Card(String label) { this.label = label; }
        boolean matches(Card target) { return this == target || this == JOKER; }
    }

    record Played(UUID player, List<Card> cards) {}
    record Verdict(UUID liar, UUID accuser, UUID penalized, List<Card> revealed) {}

    private final RandomGenerator random;
    private final Map<UUID, Integer> lives = new LinkedHashMap<>();
    private final Map<UUID, List<Card>> hands = new HashMap<>();
    private Card target;
    private UUID turn;
    private Played last;
    private boolean running;
    private long revision;

    Game(RandomGenerator random) { this.random = random; }

    List<UUID> members() { return List.copyOf(lives.keySet()); }
    boolean contains(UUID player) { return lives.containsKey(player); }
    int lives(UUID player) { return lives.getOrDefault(player, 0); }
    List<Card> hand(UUID player) { return List.copyOf(hands.getOrDefault(player, List.of())); }
    UUID host() { return lives.keySet().stream().findFirst().orElse(null); }
    UUID turn() { return turn; }
    Card target() { return target; }
    boolean running() { return running; }
    long revision() { return revision; }
    UUID previousPlayer() { return last == null ? null : last.player(); }
    int previousCount() { return last == null ? 0 : last.cards().size(); }

    void join(UUID player) {
        require(!running, "Ya hay una partida en curso.");
        require(!contains(player), "Ya eres parte de la mesa.");
        require(lives.size() < 4, "La mesa está llena.");
        lives.put(player, 3);
    }

    void start(UUID player) {
        require(Objects.equals(player, host()), "Solo quien dirige la mesa puede iniciar.");
        require(!running, "Ya hay una partida en curso.");
        require(lives.size() >= 2, "Hacen falta al menos dos jugadores.");
        running = true;
        newRound(player);
    }

    void play(UUID player, Set<Integer> slots) {
        checkTurn(player);
        List<Card> hand = hands.get(player);
        require(slots.size() >= 1 && slots.size() <= MAX_CARDS_PER_PLAY, CARD_SELECTION_PROMPT + ".");
        require(slots.stream().allMatch(i -> i >= 0 && i < hand.size()), "La selección ya no es válida.");
        List<Integer> sorted = slots.stream().sorted().toList();
        last = new Played(player, sorted.stream().map(hand::get).toList());
        for (int i = sorted.size() - 1; i >= 0; i--) hand.remove((int) sorted.get(i));
        List<UUID> following = after(player);
        turn = following.stream().filter(id -> !hands.get(id).isEmpty())
            .findFirst().orElse(following.getFirst());
        revision++;
    }

    Verdict accuse(UUID player) {
        checkTurn(player);
        require(last != null, "Todavía no hay una jugada que acusar.");
        boolean lie = last.cards().stream().anyMatch(card -> !card.matches(target));
        UUID penalized = lie ? last.player() : player;
        Verdict result = new Verdict(lie ? last.player() : null, player, penalized, last.cards());
        lives.compute(penalized, (id, count) -> count - 1);
        hands.remove(penalized);
        if (winner() == null) {
            UUID starter = lives(penalized) > 0 ? penalized : after(penalized).getFirst();
            newRound(starter);
        } else {
            turn = null;
            last = null;
            revision++;
        }
        return result;
    }

    void leave(UUID player) {
        if (!contains(player)) return;
        List<UUID> following = after(player);
        boolean interrupted = running && (player.equals(turn) || player.equals(previousPlayer()));
        lives.remove(player);
        hands.remove(player);
        if (!running) return;
        if (activeCount() <= 1) {
            turn = null;
            last = null;
            revision++;
        } else if (interrupted) {
            // Repartir conserva las vidas y evita un turno o una acusación contra un ausente.
            newRound(following.getFirst());
        }
    }

    UUID winner() {
        if (!running || activeCount() != 1) return null;
        return lives.keySet().stream().filter(id -> lives(id) > 0).findFirst().orElseThrow();
    }

    int activeCount() {
        return (int) lives.values().stream().filter(count -> count > 0).count();
    }

    void reset() {
        running = false;
        lives.replaceAll((id, count) -> 3);
        hands.clear();
        last = null;
        target = null;
        turn = null;
        revision++;
    }

    private List<UUID> after(UUID player) {
        List<UUID> seats = members();
        int start = seats.indexOf(player);
        List<UUID> following = new ArrayList<>();
        for (int offset = 1; offset < seats.size(); offset++) {
            UUID next = seats.get((start + offset) % seats.size());
            if (lives(next) > 0) following.add(next);
        }
        return following;
    }

    private void newRound(UUID starter) {
        List<Card> deck = new ArrayList<>();
        for (Card card : Card.values()) {
            deck.addAll(Collections.nCopies(card == Card.JOKER ? 2 : 6, card));
        }
        List<UUID> active = members().stream().filter(id -> lives(id) > 0).toList();
        if (deck.size() < active.size() * 5 || !active.contains(starter)) {
            reset();
            throw new IllegalStateException("No se pudo repartir. La mesa volvió a la sala de espera.");
        }
        for (int i = deck.size() - 1; i > 0; i--) Collections.swap(deck, i, random.nextInt(i + 1));
        hands.clear();
        for (int i = 0; i < active.size(); i++) {
            hands.put(active.get(i), new ArrayList<>(deck.subList(i * 5, i * 5 + 5)));
        }
        target = Card.values()[random.nextInt(3)];
        turn = starter;
        last = null;
        revision++;
    }

    private void checkTurn(UUID player) {
        require(running && lives(player) > 0 && player.equals(turn), "No puedes actuar en este turno.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}

