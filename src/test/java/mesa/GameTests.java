package mesa;

import java.util.*;

public final class GameTests {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);
    private static final UUID D = new UUID(0, 4);

    public static void main(String[] args) {
        run("reparto y distribución para 2–4 jugadores", GameTests::deal);
        run("validez de todos los valores para cada objetivo", GameTests::matches);
        run("orden y acciones inválidas", GameTests::turns);
        run("acusación correcta contra una jugada mixta", GameTests::correctAccusation);
        run("acusación incorrecta contra objetivo y comodín", GameTests::wrongAccusation);
        run("manos vacías y acusación obligatoria", GameTests::emptyHands);
        run("pérdida de las tres vidas, eliminación y victoria", GameTests::victory);
        run("eliminación con sucesor y partida en curso", GameTests::elimination);
        run("desconexión en turno y transferencia de anfitrión", GameTests::disconnectTurn);
        run("desconexión de quien hizo la última jugada", GameTests::disconnectLast);
        run("desconexión de otro participante", GameTests::disconnectOther);
        run("reinicio y victoria por abandono", GameTests::restart);
        run("capacidad y permisos del anfitrión", GameTests::lobby);
        System.out.println("Resultado: 13 pruebas aprobadas.");
    }

    private static void deal() {
        for (int seats = 2; seats <= 4; seats++) {
            Game game = start(List.of(A, B, C, D).subList(0, seats).toArray(UUID[]::new));
            Map<Game.Card, Integer> totals = new EnumMap<>(Game.Card.class);
            for (UUID id : game.members()) {
                equal(5, game.hand(id).size());
                equal(3, game.lives(id));
                game.hand(id).forEach(card -> totals.merge(card, 1, Integer::sum));
            }
            for (Game.Card card : Game.Card.values()) {
                int expected = card == Game.Card.JOKER ? 2 : 6;
                int actual = totals.getOrDefault(card, 0);
                check(actual <= expected);
                if (seats == 4) equal(expected, actual);
            }
            equal(List.of(), game.hand(new UUID(0, 5)));
            equal(Game.Card.KING, game.target());
        }
    }

    private static void matches() {
        for (Game.Card target : List.of(Game.Card.KING, Game.Card.QUEEN, Game.Card.ACE)) {
            for (Game.Card card : Game.Card.values()) {
                equal(card == target || card == Game.Card.JOKER, card.matches(target));
            }
        }
    }

    private static void turns() {
        Game game = start(A, B, C, D);
        rejected(() -> game.accuse(A));
        rejected(() -> game.play(B, Set.of(0)));
        rejected(() -> game.play(A, Set.of()));
        rejected(() -> game.play(A, Set.of(0, 1, 2, 3)));
        rejected(() -> game.play(A, Set.of(5)));
        rejected(() -> game.play(A, Set.of(-1)));
        equal(5, game.hand(A).size());
        for (UUID id : List.of(A, B, C, D)) {
            equal(id, game.turn());
            game.play(id, Set.of(0, 1, 2));
            equal(3, game.previousCount());
            equal(id, game.previousPlayer());
            equal(2, game.hand(id).size());
        }
        equal(A, game.turn());
    }

    private static void correctAccusation() {
        Game game = start(A, B, C);
        int valid = slot(game, A, true);
        int invalid = slot(game, A, false);
        List<Game.Card> expected = new TreeSet<>(Set.of(valid, invalid)).stream().map(game.hand(A)::get).toList();
        game.play(A, Set.of(valid, invalid));
        Game.Verdict verdict = game.accuse(B);
        equal(A, verdict.liar());
        equal(A, verdict.penalized());
        equal(expected, verdict.revealed());
        equal(2, game.lives(A));
        equal(A, game.turn());
        equal(null, game.previousPlayer());
        equal(5, game.hand(A).size());
    }

    private static void wrongAccusation() {
        Game game = start(A, B, C);
        int king = game.hand(A).indexOf(Game.Card.KING);
        int joker = game.hand(A).indexOf(Game.Card.JOKER);
        game.play(A, Set.of(king, joker));
        Game.Verdict verdict = game.accuse(B);
        equal(null, verdict.liar());
        equal(B, verdict.penalized());
        check(verdict.revealed().contains(Game.Card.JOKER));
        equal(2, game.lives(B));
        equal(B, game.turn());
    }

    private static void emptyHands() {
        Game game = start(A, B, C);
        game.play(A, Set.of(0, 1, 2));
        game.play(B, Set.of(0));
        game.play(C, Set.of(0, 1, 2));
        game.play(A, Set.of(0, 1));
        game.play(B, Set.of(0, 1, 2));
        game.play(C, Set.of(0, 1));
        equal(B, game.turn());
        game.play(B, Set.of(0));
        equal(C, game.turn());
        equal(List.of(), game.hand(C));
        rejected(() -> game.play(C, Set.of(0)));
        game.accuse(C);
        equal(5, game.hand(C).size());
    }

    private static void victory() {
        Game game = start(A, B);
        for (int remaining = 2; remaining >= 0; remaining--) {
            game.play(A, Set.of(slot(game, A, false)));
            game.accuse(B);
            equal(remaining, game.lives(A));
        }
        equal(B, game.winner());
        equal(List.of(), game.hand(A));
        rejected(() -> game.accuse(A));
    }

    private static void elimination() {
        Game game = start(A, B, C);
        for (int round = 0; round < 3; round++) {
            game.play(A, Set.of(slot(game, A, false)));
            game.accuse(B);
        }
        equal(0, game.lives(A));
        equal(B, game.turn());
        equal(null, game.winner());
        rejected(() -> game.play(A, Set.of(0)));
        game.play(B, Set.of(0));
        equal(C, game.turn());
        game.play(C, Set.of(0));
        equal(B, game.turn());
    }

    private static void disconnectTurn() {
        Game game = start(A, B, C);
        game.leave(A);
        equal(B, game.host());
        equal(B, game.turn());
        equal(5, game.hand(B).size());
        check(!game.contains(A));
    }

    private static void disconnectLast() {
        Game game = start(A, B, C);
        game.play(A, Set.of(0));
        game.leave(A);
        equal(null, game.previousPlayer());
        equal(B, game.turn());
        rejected(() -> game.accuse(B));
    }

    private static void disconnectOther() {
        Game game = start(A, B, C, D);
        game.play(A, Set.of(0));
        long revision = game.revision();
        game.leave(C);
        equal(revision, game.revision());
        equal(A, game.previousPlayer());
        equal(B, game.turn());
        game.play(B, Set.of(0));
        equal(D, game.turn());
    }

    private static void restart() {
        Game game = start(A, B);
        game.leave(A);
        equal(B, game.winner());
        game.reset();
        check(!game.running());
        equal(null, game.target());
        equal(List.of(), game.hand(B));
        game.join(C);
        game.start(B);
        equal(List.of(B, C), game.members());
        equal(3, game.lives(B));
        equal(3, game.lives(C));
        equal(B, game.turn());
        equal(5, game.hand(C).size());
    }

    private static void lobby() {
        Game game = new Game(new Random(0));
        game.join(A);
        rejected(() -> game.start(A));
        rejected(() -> game.join(A));
        game.join(B);
        rejected(() -> game.start(B));
        game.join(C);
        game.join(D);
        rejected(() -> game.join(new UUID(0, 5)));
        game.start(A);
        rejected(() -> game.start(A));
        rejected(() -> game.join(new UUID(0, 5)));
    }

    private static int slot(Game game, UUID id, boolean valid) {
        List<Game.Card> hand = game.hand(id);
        for (int i = 0; i < hand.size(); i++) {
            if (hand.get(i).matches(game.target()) == valid) return i;
        }
        throw new AssertionError("El reparto de prueba no tiene una carta apropiada.");
    }

    private static Game start(UUID... seats) {
        // Reparto repetible con Rey como objetivo, basado en los intercambios de Fisher–Yates.
        Game game = new Game(new Random(0) {
            @Override
            public int nextInt(int bound) {
                return switch (bound) {
                    case 20, 3 -> 0;
                    case 7 -> 1;
                    default -> bound - 1;
                };
            }
        });
        for (UUID id : seats) game.join(id);
        game.start(seats[0]);
        return game;
    }

    private static void run(String name, Runnable test) {
        try {
            test.run();
            System.out.println("OK  " + name);
        } catch (AssertionError | RuntimeException failure) {
            throw new AssertionError("Falló: " + name, failure);
        }
    }

    private static void rejected(Runnable test) {
        try {
            test.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Se aceptó una acción inválida.");
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError("La condición no se cumplió.");
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Esperado: " + expected + ". Obtenido: " + actual);
        }
    }
}

