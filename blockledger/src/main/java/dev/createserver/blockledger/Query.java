package dev.createserver.blockledger;

record Query(String dimension, int x, int y, int z, int radius, long since,
             String user, Action action, String block, int page) {

    boolean matches(Entry row) {
        return (user.isEmpty() || user.equalsIgnoreCase(row.actor()) || user.equals(row.uuid()))
                && (action == null || action == row.action())
                && (block.isEmpty() || block.equals(Entry.blockId(row.before())) || block.equals(Entry.blockId(row.after())));
    }
}
