package cz.mei.plugin;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import java.util.*;

/** Male A* po blocich: kudy obejit zed, diru nebo lavu. */
final class PathFinder {
    private record Node(Block block, Node parent, int cost, double score) {}

    private static boolean stand(Block b) {
        if (!b.isPassable() || !b.getRelative(0, 1, 0).isPassable() || b.getType() == Material.LAVA
                || b.getType() == Material.COBWEB) return false;
        Block under = b.getRelative(0, -1, 0);
        return under.getType().isSolid() || under.getType() == Material.WATER || b.getType() == Material.WATER;
    }

    /** True, kdyz se da jit rovnou. */
    static boolean clear(Location from, Location to) {
        var dir = to.toVector().subtract(from.toVector()).setY(0);
        double length = Math.min(dir.length(), 12);
        if (length < 1) return true;
        dir.normalize();
        Location at = from.clone();
        for (double d = 0.7; d < length; d += 0.7) {
            at.add(dir.getX() * 0.7, 0, dir.getZ() * 0.7);
            Block b = at.getBlock();
            if (!b.isPassable() || b.getType() == Material.LAVA) return false;
            if (b.getRelative(0, -1, 0).isPassable() && b.getRelative(0, -2, 0).isPassable()
                    && b.getRelative(0, -3, 0).isPassable()) return false;
        }
        return true;
    }

    /** Dalsi bod cesty (par bloku dopredu), nebo null. */
    static Location next(Location from, Location to) {
        Block start = from.getBlock(), goal = to.getBlock();
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::score));
        Set<Block> seen = new HashSet<>();
        Node first = new Node(start, null, 0, 0), best = first;
        double bestDist = start.getLocation().distanceSquared(goal.getLocation());
        open.add(first);
        seen.add(start);
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!open.isEmpty() && seen.size() < 500) {
            Node n = open.poll();
            double dist = n.block.getLocation().distanceSquared(goal.getLocation());
            if (dist < bestDist) { best = n; bestDist = dist; }
            if (dist <= 2) break;
            for (int[] s : sides) {
                for (int dy : new int[]{0, 1, -1, -2, -3}) {
                    Block b = n.block.getRelative(s[0], dy, s[1]);
                    if (dy == 1 && !n.block.getRelative(0, 2, 0).isPassable()) continue;
                    if (!stand(b) || !seen.add(b)) continue;
                    int cost = n.cost + 1 + (b.getType() == Material.WATER ? 3 : 0);
                    open.add(new Node(b, n, cost, cost + Math.sqrt(b.getLocation().distanceSquared(goal.getLocation()))));
                    break;
                }
            }
        }
        if (best == first) return null;
        List<Node> way = new ArrayList<>();
        for (Node n = best; n.parent != null; n = n.parent) way.add(n);
        Block step = way.get(Math.max(0, way.size() - 2)).block;
        return step.getLocation().add(0.5, 0, 0.5);
    }
}
