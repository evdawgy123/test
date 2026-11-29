package com.evdawgy.egp;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.util.noise.SimplexOctaveGenerator;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Random;

/** Terrain for the six dimensions. Each is a small bordered world. */
final class DimGen extends ChunkGenerator {
    final String id;
    private SimplexOctaveGenerator n2, n3, detail;
    private long seed = Long.MIN_VALUE;

    DimGen(String id) {
        this.id = id;
    }

    static int sea(String id) {
        return switch (id) {
            case "sunken" -> 90;
            case "frozen" -> 62;
            default -> -1000;
        };
    }

    static Material ore(String id) {
        return switch (id) {
            case "sky" -> Material.LIGHT_BLUE_GLAZED_TERRACOTTA;
            case "sunken" -> Material.PEARLESCENT_FROGLIGHT;
            case "clockwork" -> Material.RAW_COPPER_BLOCK;
            case "fungal" -> Material.VERDANT_FROGLIGHT;
            case "frozen" -> Material.AMETHYST_BLOCK;
            default -> Material.GLOWSTONE;
        };
    }

    private void init(long s) {
        if (seed == s && n2 != null) return;
        seed = s;
        n2 = new SimplexOctaveGenerator(s, 4);
        n2.setScale(1 / 160.0);
        n3 = new SimplexOctaveGenerator(s + 1, 3);
        n3.setScale(1 / 60.0);
        detail = new SimplexOctaveGenerator(s + 2, 2);
        detail.setScale(1 / 24.0);
    }

    private double h2(int x, int z) {
        return n2.noise(x, z, 0.5, 0.5, true);
    }

    private double d2(int x, int z) {
        return detail.noise(x, z, 0.5, 0.5, true);
    }

    @Override
    public void generateNoise(@NotNull WorldInfo info, @NotNull Random random, int cx, int cz, @NotNull ChunkData data) {
        init(info.getSeed());
        int min = data.getMinHeight(), max = data.getMaxHeight();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = cx * 16 + lx, z = cz * 16 + lz;
                switch (id) {
                    case "sky" -> sky(data, lx, lz, x, z);
                    case "sunken" -> {
                        int h = (int) (30 + 12 * h2(x, z) + 3 * d2(x, z));
                        column(data, lx, lz, min, h, Material.STONE, d2(x, z) > 0.4 ? Material.GRAVEL : Material.SAND, 3);
                        for (int y = h + 1; y <= sea(id); y++) data.setBlock(lx, y, lz, Material.WATER);
                    }
                    case "clockwork" -> {
                        int h = (int) (64 + 8 * h2(x, z) + 3 * d2(x, z));
                        column(data, lx, lz, min, h, Material.SANDSTONE, d2(x, z) > 0.2 ? Material.RED_SAND : Material.SAND, 4);
                        for (int y = min + 1; y < h - 12; y++) data.setBlock(lx, y, lz, Material.STONE);
                    }
                    case "fungal" -> {
                        int floor = (int) (32 + 12 * h2(x, z) + 3 * d2(x, z));
                        column(data, lx, lz, 0, floor, Material.STONE, Material.MYCELIUM, 1);
                        data.setBlock(lx, floor - 1, lz, Material.DIRT);
                        int ceil = (int) (100 + 8 * h2(x + 999, z) + 4 * d2(x, z + 999));
                        for (int y = ceil; y < 127; y++) data.setBlock(lx, y, lz, y == ceil ? Material.ROOTED_DIRT : Material.STONE);
                        data.setBlock(lx, 127, lz, Material.BEDROCK);
                        data.setBlock(lx, 0, lz, Material.BEDROCK);
                    }
                    case "frozen" -> {
                        int h = (int) (60 + 16 * h2(x, z) + 4 * d2(x, z));
                        column(data, lx, lz, min, h, Material.STONE, Material.SNOW_BLOCK, 2);
                        if (h > 72) data.setBlock(lx, h - 2, lz, Material.PACKED_ICE);
                        for (int y = h + 1; y <= sea(id); y++) data.setBlock(lx, y, lz, y == sea(id) ? Material.ICE : Material.WATER);
                    }
                    default -> {
                        int h = (int) (68 + 10 * h2(x, z) + 3 * d2(x, z));
                        double c = d2(x + 500, z - 500);
                        Material top = c > 0.35 ? Material.PINK_WOOL : c > -0.1 ? Material.LIGHT_BLUE_WOOL : c > -0.45 ? Material.WHITE_WOOL : Material.MAGENTA_WOOL;
                        column(data, lx, lz, min, h, Material.CALCITE, top, 1);
                        for (int y = h - 4; y < h; y++) data.setBlock(lx, y, lz, Material.PINK_TERRACOTTA);
                    }
                }
                if (!id.equals("fungal") && !id.equals("sky")) data.setBlock(lx, min, lz, Material.BEDROCK);
            }
        }
    }

    private static void column(ChunkData data, int lx, int lz, int from, int top, Material body, Material surface, int depth) {
        for (int y = from; y <= top; y++) data.setBlock(lx, y, lz, y > top - depth ? surface : body);
    }

    /** Floating islands over a sea of clouds. */
    private void sky(ChunkData data, int lx, int lz, int x, int z) {
        if (h2(x + 300, z) > 0.1) {
            for (int y = 28; y <= 30; y++) data.setBlock(lx, y, lz, Material.WHITE_WOOL);
        }
        int top = Integer.MIN_VALUE;
        for (int y = 150; y >= 55; y--) {
            double band = 1 - Math.abs(y - 100) / 45.0;
            double d = n3.noise(x, y * 1.6, z, 0.5, 0.5, true) + band * 0.65 - 0.7;
            if (d > 0) {
                Material m;
                if (top == Integer.MIN_VALUE || y > top) {
                    m = Material.GRASS_BLOCK;
                    top = y;
                } else m = y > top - 4 ? Material.DIRT : Material.STONE;
                data.setBlock(lx, y, lz, m);
            } else if (top != Integer.MIN_VALUE && y < top) {
                top = Integer.MIN_VALUE; // gap - next solid starts a new island surface
            }
        }
    }

    @Override
    public @NotNull List<BlockPopulator> getDefaultPopulators(@NotNull org.bukkit.World world) {
        return List.of(new Decor(this));
    }

    @Override
    public boolean shouldGenerateCaves() {
        return false;
    }

    @Override
    public boolean shouldGenerateDecorations() {
        return false;
    }

    @Override
    public boolean shouldGenerateMobs() {
        return true;
    }

    @Override
    public boolean shouldGenerateStructures() {
        return false;
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo worldInfo) {
        Biome b = switch (id) {
            case "sky" -> Biome.MEADOW;
            case "sunken" -> Biome.WARM_OCEAN;
            case "clockwork" -> Biome.BADLANDS;
            case "fungal" -> Biome.MUSHROOM_FIELDS;
            case "frozen" -> Biome.ICE_SPIKES;
            default -> Biome.CHERRY_GROVE;
        };
        return new BiomeProvider() {
            @Override
            public @NotNull Biome getBiome(@NotNull WorldInfo w, int x, int y, int z) {
                return b;
            }

            @Override
            public @NotNull List<Biome> getBiomes(@NotNull WorldInfo w) {
                return List.of(b);
            }
        };
    }

    // ------------------------------------------------------------------ decorations

    private static final class Decor extends BlockPopulator {
        private final DimGen g;

        Decor(DimGen g) {
            this.g = g;
        }

        private static int top(LimitedRegion r, int x, int z, int from, int to) {
            for (int y = from; y >= to; y--) {
                if (!r.isInRegion(x, y, z)) continue;
                Material m = r.getType(x, y, z);
                if (m.isSolid()) return y;
            }
            return Integer.MIN_VALUE;
        }

        private static void set(LimitedRegion r, int x, int y, int z, Material m) {
            if (r.isInRegion(x, y, z)) r.setType(x, y, z, m);
        }

        private static boolean is(LimitedRegion r, int x, int y, int z, Material m) {
            return r.isInRegion(x, y, z) && r.getType(x, y, z) == m;
        }

        @Override
        public void populate(@NotNull WorldInfo info, @NotNull Random rnd, int cx, int cz, @NotNull LimitedRegion r) {
            int bx = cx * 16, bz = cz * 16;
            Material ore = ore(g.id);
            // ores: small veins inside the main rock
            Material host = switch (g.id) {
                case "clockwork" -> Material.SANDSTONE;
                case "dream" -> Material.CALCITE;
                default -> Material.STONE;
            };
            for (int i = 0; i < 6; i++) {
                int x = bx + rnd.nextInt(16), z = bz + rnd.nextInt(16), y = 5 + rnd.nextInt(140);
                for (int k = 0; k < 4; k++) {
                    int vx = x + rnd.nextInt(3) - 1, vy = y + rnd.nextInt(3) - 1, vz = z + rnd.nextInt(3) - 1;
                    if (is(r, vx, vy, vz, host)) set(r, vx, vy, vz, ore);
                }
            }
            int x = bx + 4 + rnd.nextInt(8), z = bz + 4 + rnd.nextInt(8);
            switch (g.id) {
                case "sky" -> {
                    int y = top(r, x, z, 150, 55);
                    if (y != Integer.MIN_VALUE && is(r, x, y, z, Material.GRASS_BLOCK) && rnd.nextDouble() < 0.5) {
                        r.generateTree(new Location(null, x, y + 1, z), rnd, rnd.nextBoolean() ? TreeType.BIRCH : TreeType.TREE);
                    }
                    if (rnd.nextDouble() < 0.12) {
                        int wx = bx + rnd.nextInt(16), wz = bz + rnd.nextInt(16);
                        int wy = top(r, wx, wz, 150, 55);
                        if (wy != Integer.MIN_VALUE) {
                            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                                if (is(r, wx + d[0], wy, wz + d[1], Material.AIR) && is(r, wx + d[0], wy - 1, wz + d[1], Material.AIR)) {
                                    set(r, wx, wy, wz, Material.WATER);
                                    break;
                                }
                            }
                        }
                    }
                }
                case "sunken" -> {
                    int y = top(r, x, z, 89, 5);
                    if (y == Integer.MIN_VALUE) return;
                    if (rnd.nextDouble() < 0.25) {
                        int hgt = 3 + rnd.nextInt(7);
                        for (int k = 1; k <= hgt; k++) set(r, x, y + k, z, rnd.nextDouble() < 0.2 ? Material.CRACKED_STONE_BRICKS : Material.PRISMARINE_BRICKS);
                        set(r, x, y + hgt + 1, z, Material.SEA_LANTERN);
                    }
                    if (rnd.nextDouble() < 0.08) {
                        for (int ax = -2; ax <= 2; ax++)
                            for (int az = -2; az <= 2; az++)
                                for (int ay = 1; ay <= 4; ay++) {
                                    boolean wall = Math.abs(ax) == 2 || Math.abs(az) == 2 || ay == 4;
                                    boolean door = az == -2 && ax == 0 && ay <= 2;
                                    if (wall && !door) set(r, x + ax, y + ay, z + az, Material.DARK_PRISMARINE);
                                }
                        set(r, x, y + 1, z, Material.SEA_LANTERN);
                    }
                    for (int i = 0; i < 6; i++) {
                        int kx = bx + rnd.nextInt(16), kz = bz + rnd.nextInt(16), ky = top(r, kx, kz, 89, 5);
                        if (ky != Integer.MIN_VALUE && is(r, kx, ky + 1, kz, Material.WATER)) set(r, kx, ky + 1, kz, rnd.nextBoolean() ? Material.SEAGRASS : Material.KELP);
                    }
                }
                case "clockwork" -> {
                    int y = top(r, x, z, 100, 40);
                    if (y == Integer.MIN_VALUE) return;
                    if (rnd.nextDouble() < 0.2) {
                        int hgt = 3 + rnd.nextInt(5);
                        Material[] cu = {Material.CUT_COPPER, Material.EXPOSED_CUT_COPPER, Material.WEATHERED_CUT_COPPER, Material.OXIDIZED_CUT_COPPER};
                        for (int k = 1; k <= hgt; k++) set(r, x, y + k, z, cu[rnd.nextInt(cu.length)]);
                    }
                    if (rnd.nextDouble() < 0.05) {
                        boolean alongX = rnd.nextBoolean();
                        for (int a = 0; a < 24; a++) {
                            double ang = a * Math.PI * 2 / 24;
                            int ox = (int) Math.round(Math.cos(ang) * 3), oy = (int) Math.round(Math.sin(ang) * 3) + 4;
                            set(r, alongX ? x + ox : x, y + oy, alongX ? z : z + ox, a % 3 == 0 ? Material.WAXED_COPPER_BLOCK : Material.EXPOSED_COPPER);
                        }
                    }
                    if (rnd.nextDouble() < 0.5 && is(r, x, y + 1, z, Material.AIR)) set(r, x, y + 1, z, Material.DEAD_BUSH);
                }
                case "fungal" -> {
                    int y = -1;
                    for (int yy = 20; yy < 90; yy++) {
                        if (is(r, x, yy, z, Material.MYCELIUM) && is(r, x, yy + 1, z, Material.AIR)) {
                            y = yy;
                            break;
                        }
                    }
                    if (y > 0 && rnd.nextDouble() < 0.45) {
                        r.generateTree(new Location(null, x, y + 1, z), rnd, rnd.nextBoolean() ? TreeType.RED_MUSHROOM : TreeType.BROWN_MUSHROOM);
                    } else if (y > 0) {
                        set(r, x, y + 1, z, rnd.nextBoolean() ? Material.RED_MUSHROOM : Material.BROWN_MUSHROOM);
                    }
                    for (int i = 0; i < 3; i++) {
                        int sx = bx + rnd.nextInt(16), sz = bz + rnd.nextInt(16);
                        for (int yy = 90; yy < 126; yy++) {
                            if (is(r, sx, yy, sz, Material.ROOTED_DIRT) && is(r, sx, yy - 1, sz, Material.AIR)) {
                                set(r, sx, yy - 1, sz, Material.SHROOMLIGHT);
                                break;
                            }
                        }
                    }
                }
                case "frozen" -> {
                    int y = top(r, x, z, 120, 40);
                    if (y == Integer.MIN_VALUE || y < sea(g.id)) return;
                    if (rnd.nextDouble() < 0.12) {
                        int hgt = 6 + rnd.nextInt(12);
                        for (int k = 1; k <= hgt; k++) {
                            int rad = k < hgt / 3 ? 1 : 0;
                            for (int ax = -rad; ax <= rad; ax++) for (int az = -rad; az <= rad; az++) set(r, x + ax, y + k, z + az, Material.PACKED_ICE);
                        }
                    }
                }
                default -> {
                    int y = top(r, x, z, 110, 40);
                    if (y == Integer.MIN_VALUE) return;
                    if (rnd.nextDouble() < 0.35) {
                        int hgt = 4 + rnd.nextInt(3);
                        for (int k = 1; k <= hgt; k++) set(r, x, y + k, z, Material.STRIPPED_BIRCH_LOG);
                        Material puff = rnd.nextBoolean() ? Material.PINK_WOOL : Material.MAGENTA_WOOL;
                        for (int ax = -2; ax <= 2; ax++)
                            for (int ay = -2; ay <= 2; ay++)
                                for (int az = -2; az <= 2; az++)
                                    if (ax * ax + ay * ay + az * az <= 5) set(r, x + ax, y + hgt + 1 + ay, z + az, puff);
                    }
                    if (rnd.nextDouble() < 0.06) {
                        int fy = y + 18 + rnd.nextInt(12);
                        for (int layer = 0; layer < 5; layer++) {
                            int rad = 4 - layer;
                            for (int ax = -rad; ax <= rad; ax++)
                                for (int az = -rad; az <= rad; az++)
                                    if (ax * ax + az * az <= rad * rad + 1) set(r, x + ax, fy - layer, z + az, layer == 0 ? Material.GRASS_BLOCK : Material.PINK_TERRACOTTA);
                        }
                    }
                }
            }
        }
    }
}
