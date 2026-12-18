package dev.createserver.blockledger;

enum Action {
    BREAK("сломал"), PLACE("поставил"), EXPLOSION("взрыв"),
    CONTAINER("контейнер"), ROLLBACK("откат"), RESTORE("восстановление");

    final String label;

    Action(String label) {
        this.label = label;
    }

    boolean changesBlock() {
        return this != CONTAINER;
    }

    boolean reversible() {
        return this == BREAK || this == PLACE || this == EXPLOSION;
    }
}
