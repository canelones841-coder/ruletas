package me.casino;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Ruleta de 8 casillas: cada una con su premio (multiplicador), probabilidad y color. */
final class Ruleta implements Listener {
    private static final int N = 8;
    /** Deben coincidir con los carteles del resource pack. */
    private static final int[] MULTIPLICADORES = {0, 1, 2, 3, 4, 5, 10, 20, 50, 100};
    private static final Material[] TINTES = {
            Material.RED_CONCRETE, Material.ORANGE_CONCRETE, Material.YELLOW_CONCRETE, Material.LIME_CONCRETE,
            Material.GREEN_CONCRETE, Material.CYAN_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.BLUE_CONCRETE,
            Material.PURPLE_CONCRETE, Material.MAGENTA_CONCRETE, Material.PINK_CONCRETE, Material.BROWN_CONCRETE,
            Material.WHITE_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.GRAY_CONCRETE, Material.BLACK_CONCRETE};
    private static final int[] RGB = {
            0xD81E2C, 0xF07018, 0xF8D820, 0x70C820, 0x18B050, 0x10B0D0, 0x40A0F0, 0x1850D0,
            0x8020B0, 0xC830B8, 0xF080A8, 0x80502C, 0xF0F0F0, 0x9C9C9C, 0x50545C, 0x1C1C22};

    private static final class Casilla {
        int mult;
        double chance;
        int color;

        Casilla(int mult, double chance, int color) {
            this.mult = mult;
            this.chance = chance;
            this.color = color;
        }
    }

    private final CasinoPlugin plugin;
    private final File archivo;
    private final Casilla[] casillas = new Casilla[N];
    private int apuesta = 1;
    private final Map<String, Giro> activos = new HashMap<>();

    Ruleta(CasinoPlugin plugin) {
        this.plugin = plugin;
        this.archivo = new File(plugin.getDataFolder(), "ruleta.yml");
    }

    void cargar() {
        int[] mult = {2, 0, 1, 3, 0, 1, 5, 10};
        double[] chance = {8, 24, 20, 5, 25, 15, 2, 1};
        int[] color = {2, 1, 0, 8, 7, 5, 4, 14};
        YamlConfiguration y = YamlConfiguration.loadConfiguration(archivo);
        apuesta = Math.max(1, Math.min(64, y.getInt("apuesta", 1)));
        for (int i = 0; i < N; i++) {
            String k = "casillas." + i + ".";
            casillas[i] = new Casilla(y.getInt(k + "multiplicador", mult[i]), y.getDouble(k + "chance", chance[i]),
                    Math.floorMod(y.getInt(k + "color", color[i]), RGB.length));
        }
        if (!archivo.exists()) guardar();
    }

    private void guardar() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("apuesta", apuesta);
        for (int i = 0; i < N; i++) {
            String k = "casillas." + i + ".";
            y.set(k + "multiplicador", casillas[i].mult);
            y.set(k + "chance", casillas[i].chance);
            y.set(k + "color", casillas[i].color);
        }
        try {
            y.save(archivo);
        } catch (IOException e) {
            plugin.getLogger().severe("No se pudo guardar ruleta.yml: " + e.getMessage());
        }
    }

    /** La rueda con los colores y carteles actuales. */
    ItemStack rueda() {
        ItemStack item = Items.modelo("ruleta_rueda", "Rueda");
        ItemMeta meta = item.getItemMeta();
        CustomModelDataComponent datos = meta.getCustomModelDataComponent();
        List<Color> colores = new ArrayList<>();
        List<String> carteles = new ArrayList<>();
        for (Casilla c : casillas) {
            colores.add(Color.fromRGB(RGB[c.color]));
            carteles.add("x" + c.mult);
        }
        datos.setColors(colores);
        datos.setStrings(carteles);
        meta.setCustomModelDataComponent(datos);
        item.setItemMeta(meta);
        return item;
    }

    private double total() {
        double t = 0;
        for (Casilla c : casillas) t += c.chance;
        return t;
    }

    private int sortear() {
        double r = ThreadLocalRandom.current().nextDouble(total());
        for (int i = 0; i < N; i++) {
            r -= casillas[i].chance;
            if (r < 0) return i;
        }
        for (int i = N - 1; i >= 0; i--) if (casillas[i].chance > 0) return i;
        return 0;
    }

    boolean girando(String id) {
        return activos.containsKey(id);
    }

    void terminarTodas() {
        new ArrayList<>(activos.values()).forEach(Giro::terminar);
    }

    void jugar(Player j, Entity zona) {
        String id = Maquinas.id(zona);
        if (activos.containsKey(id)) {
            j.sendActionBar(Items.texto("La ruleta esta girando...", NamedTextColor.YELLOW));
            return;
        }
        if (total() <= 0) {
            j.sendMessage(Items.texto("La ruleta no tiene porcentajes configurados.", NamedTextColor.RED));
            return;
        }
        ItemStack mano = j.getInventory().getItemInMainHand();
        if (!plugin.esMoneda(mano) || mano.getAmount() < apuesta) {
            j.sendMessage(Items.texto("Necesitas " + apuesta + " moneda(s) en la mano.", NamedTextColor.RED));
            return;
        }
        if (!(Maquinas.partes(zona).get("rueda") instanceof ItemDisplay rueda)) return;
        mano.setAmount(mano.getAmount() - apuesta);
        rueda.setItemStack(rueda());
        Giro g = new Giro(j.getUniqueId(), id, rueda, zona.getLocation(), sortear());
        activos.put(id, g);
        g.runTaskTimer(plugin, 0, 2);
    }

    /** Angulo en sentido horario visto de frente. */
    private static void girar(ItemDisplay d, double grados) {
        if (!d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(2);
        Transformation t = d.getTransformation();
        d.setTransformation(new Transformation(t.getTranslation(),
                new Quaternionf().rotateZ((float) Math.toRadians(-(grados % 360))), t.getScale(), t.getRightRotation()));
    }

    private final class Giro extends BukkitRunnable {
        private static final int PASOS = 60;
        private final UUID jugador;
        private final String id;
        private final ItemDisplay rueda;
        private final Location lugar;
        private final int mult;
        private final int premio;
        private final ItemStack moneda;
        private final double destino;
        private int paso;
        private int ultima;

        Giro(UUID jugador, String id, ItemDisplay rueda, Location lugar, int casilla) {
            this.jugador = jugador;
            this.id = id;
            this.rueda = rueda;
            this.lugar = lugar;
            this.mult = casillas[casilla].mult;
            this.premio = apuesta * mult;
            this.moneda = plugin.moneda();
            // 5 vueltas y frena con la casilla ganadora arriba, bajo la flecha
            this.destino = 5 * 360 + Math.floorMod(-casilla * 45, 360) + ThreadLocalRandom.current().nextDouble(-17, 17);
        }

        @Override
        public void run() {
            paso++;
            double resto = 1 - (double) paso / PASOS;
            double angulo = destino * (1 - resto * resto * resto);
            girar(rueda, angulo);
            int actual = (int) ((angulo + 22.5) / 45);
            if (actual != ultima) {
                ultima = actual;
                lugar.getWorld().playSound(lugar, Sound.UI_BUTTON_CLICK, 0.6f, 1.8f);
            }
            if (paso >= PASOS) terminar();
        }

        void terminar() {
            if (activos.remove(id) == null) return;
            cancel();
            girar(rueda, destino);
            Player j = Bukkit.getPlayer(jugador);
            if (premio <= 0) {
                lugar.getWorld().playSound(lugar, Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.7f);
                if (j != null) j.sendActionBar(Items.texto("Sin premio, suerte la proxima.", NamedTextColor.GRAY));
                return;
            }
            plugin.tiradas().entregar(jugador, moneda, premio);
            lugar.getWorld().playSound(lugar, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
            lugar.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, lugar.clone().add(0, 2, 0), 40, 0.5, 0.5, 0.5, 0.3);
            if (j != null) {
                j.sendMessage(Items.texto("x" + mult + " - Ganaste " + premio + " moneda(s)", NamedTextColor.GREEN));
            }
        }
    }

    // ---------- menu ----------

    /** casilla -1 = vista general. */
    private static final class Vista implements InventoryHolder {
        final int casilla;
        Inventory inv;

        Vista(int casilla) {
            this.casilla = casilla;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final int[] HUECOS = {9, 10, 11, 12, 14, 15, 16, 17};

    private String real(int i) {
        double t = total();
        return String.format(Locale.US, "%.1f%%", t <= 0 ? 0 : casillas[i].chance * 100 / t);
    }

    private static String nombre(int mult) {
        return mult == 0 ? "Nada (x0)" : "x" + mult;
    }

    void menu(Player j) {
        Vista v = new Vista(-1);
        v.inv = Bukkit.createInventory(v, 27, Items.texto("Casino - Ruleta", NamedTextColor.DARK_RED));
        double devuelve = 0;
        for (int i = 0; i < N; i++) {
            Casilla c = casillas[i];
            devuelve += c.mult * c.chance;
            v.inv.setItem(HUECOS[i], Items.boton(TINTES[c.color], "Casilla " + (i + 1) + ": " + nombre(c.mult),
                    NamedTextColor.YELLOW, "Peso: " + c.chance, "Sale el " + real(i), "Clic para editar"));
        }
        double t = total();
        String promedio = String.format(Locale.US, "%.0f%%", t <= 0 ? 0 : devuelve * 100 / t);
        v.inv.setItem(4, Items.boton(Material.BOOK, "Devuelve en promedio: " + promedio, NamedTextColor.AQUA,
                "Mas de 100% significa que regala monedas"));
        v.inv.setItem(18, Items.boton(Material.ARROW, "Volver", NamedTextColor.WHITE));
        v.inv.setItem(21, Items.boton(Material.RED_DYE, "Apuesta -1", NamedTextColor.RED));
        v.inv.setItem(22, Items.boton(Material.SUNFLOWER, "Apuesta: " + apuesta + " moneda(s)", NamedTextColor.GOLD));
        v.inv.setItem(23, Items.boton(Material.LIME_DYE, "Apuesta +1", NamedTextColor.GREEN));
        j.openInventory(v.inv);
    }

    private void editar(Player j, int i) {
        Casilla c = casillas[i];
        Vista v = new Vista(i);
        v.inv = Bukkit.createInventory(v, 54, Items.texto("Ruleta - Casilla " + (i + 1), NamedTextColor.DARK_RED));
        v.inv.setItem(4, Items.boton(TINTES[c.color], nombre(c.mult), NamedTextColor.YELLOW, "Sale el " + real(i)));
        v.inv.setItem(10, Items.boton(Material.RED_DYE, "Premio anterior", NamedTextColor.RED));
        v.inv.setItem(13, Items.boton(Material.GOLD_INGOT, "Premio: " + nombre(c.mult), NamedTextColor.GOLD));
        v.inv.setItem(16, Items.boton(Material.LIME_DYE, "Premio siguiente", NamedTextColor.GREEN));
        v.inv.setItem(19, Items.boton(Material.RED_CONCRETE, "Peso -10", NamedTextColor.RED));
        v.inv.setItem(20, Items.boton(Material.PINK_DYE, "Peso -1", NamedTextColor.RED));
        v.inv.setItem(22, Items.boton(Material.CLOCK, "Peso: " + c.chance, NamedTextColor.YELLOW, "Sale el " + real(i)));
        v.inv.setItem(24, Items.boton(Material.GREEN_DYE, "Peso +1", NamedTextColor.GREEN));
        v.inv.setItem(25, Items.boton(Material.LIME_CONCRETE, "Peso +10", NamedTextColor.GREEN));
        for (int k = 0; k < TINTES.length; k++) {
            v.inv.setItem(28 + k + (k / 8), Items.boton(TINTES[k], k == c.color ? "Color actual" : "Usar este color",
                    NamedTextColor.WHITE));
        }
        v.inv.setItem(49, Items.boton(Material.ARROW, "Volver", NamedTextColor.WHITE));
        j.openInventory(v.inv);
    }

    /** Actualiza las ruletas que ya estan puestas y cargadas. */
    private void refrescar() {
        ItemStack nueva = rueda();
        Bukkit.getWorlds().forEach(w -> w.getEntitiesByClass(ItemDisplay.class).forEach(d -> {
            if ("rueda".equals(d.getPersistentDataContainer().get(Maquinas.PARTE,
                    org.bukkit.persistence.PersistentDataType.STRING)) && !girando(Maquinas.id(d))) {
                d.setItemStack(nueva);
            }
        }));
    }

    @EventHandler
    public void alArrastrar(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Vista) e.setCancelled(true);
    }

    @EventHandler
    public void alHacerClic(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Vista v)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player j) || !j.hasPermission("casino.admin")) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (!e.isLeftClick() && !e.isRightClick()) return;
        int slot = e.getSlot();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (j.getOpenInventory().getTopInventory().getHolder() != v) return;
            if (v.casilla < 0) general(j, slot);
            else casilla(j, v.casilla, slot);
        });
    }

    private void general(Player j, int slot) {
        for (int i = 0; i < N; i++) {
            if (slot == HUECOS[i]) {
                editar(j, i);
                return;
            }
        }
        if (slot == 18) plugin.getServer().dispatchCommand(j, "casino menu");
        if (slot == 21 || slot == 23) {
            apuesta = Math.max(1, Math.min(64, apuesta + (slot == 21 ? -1 : 1)));
            guardar();
            menu(j);
        }
    }

    private void casilla(Player j, int i, int slot) {
        Casilla c = casillas[i];
        if (slot == 49) {
            menu(j);
            return;
        }
        int k = slot >= 28 && slot <= 35 ? slot - 28 : slot >= 37 && slot <= 44 ? slot - 29 : -1;
        if (k >= 0) c.color = k;
        else if (slot == 10 || slot == 16) c.mult = otro(c.mult, slot == 10 ? -1 : 1);
        else if (slot == 19) peso(c, -10);
        else if (slot == 20) peso(c, -1);
        else if (slot == 24) peso(c, 1);
        else if (slot == 25) peso(c, 10);
        else return;
        guardar();
        refrescar();
        editar(j, i);
    }

    private static void peso(Casilla c, double d) {
        c.chance = Math.max(0, Math.min(1000, c.chance + d));
    }

    private static int otro(int actual, int paso) {
        int pos = 0;
        for (int i = 0; i < MULTIPLICADORES.length; i++) if (MULTIPLICADORES[i] == actual) pos = i;
        return MULTIPLICADORES[Math.floorMod(pos + paso, MULTIPLICADORES.length)];
    }
}
