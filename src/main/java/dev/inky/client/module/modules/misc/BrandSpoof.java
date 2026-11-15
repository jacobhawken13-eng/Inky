package dev.inky.client.module.modules.misc;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Hides that the game runs on Fabric.
 *
 * <p>What a server can see:
 * <ul>
 *   <li><b>Brand.</b> Right after login the client names itself; Fabric makes that "fabric".
 *       Here it says "vanilla" (ConnectionMixin).</li>
 *   <li><b>Channels.</b> Fabric API tells the server every mod channel it listens on, two ways:
 *       the old {@code minecraft:register} list, and the common-networking handshake, where a
 *       server that sends {@code c:version} gets {@code c:version} and a {@code c:register} list
 *       back ("probed" channels, such as {@code fabric-menu-api-v1:open_screen}). A vanilla client
 *       answers neither. Here nothing goes out but what a vanilla client sends: only
 *       {@code minecraft:} payloads, and not the register lists. So no {@code c:}, {@code fabric:}
 *       or mod-channel packet leaves the game.</li>
 *   <li><b>Translations.</b> A sign or item carrying a mod's translation key comes back
 *       translated from a modded game. Here signs and anvils read it as vanilla does
 *       (SignEditScreenMixin, AnvilScreenMixin, VanillaText).</li>
 * </ul>
 * The brand and channels go out while joining, so switch this on before you connect.
 */
public class BrandSpoof extends Module {

    public static BrandSpoof INSTANCE;

    public static final String VANILLA = "vanilla";

    public final BooleanSetting brand = register(new BooleanSetting("Vanilla Brand",
        "Tell servers the game is vanilla instead of fabric", true));
    public final BooleanSetting channels = register(new BooleanSetting("Hide Channels",
        "Send servers only what a vanilla client sends: no mod channel lists, no Fabric handshake answers (c:version, c:register), no mod packets", true));
    public final BooleanSetting translations = register(new BooleanSetting("Hide Mod Translations",
        "Signs and anvils read mod text the way a game without mods does, so servers cannot probe for mods with it", true));

    public BrandSpoof() {
        super("BrandSpoof", "Hides that you are on Fabric: vanilla brand, no mod channels, no mod translations", Category.MISC);
        INSTANCE = this;
    }

    /** True while signs and anvils should read text as vanilla does. */
    public static boolean hideTranslations() {
        return INSTANCE != null && INSTANCE.isEnabled() && INSTANCE.translations.get();
    }

    /**
     * True for a custom payload a vanilla client sends too: the {@code minecraft:} ones (the brand),
     * but not the channel lists, which only a modded client sends.
     */
    public static boolean vanillaSends(net.minecraft.resources.Identifier id) {
        if (!id.getNamespace().equals("minecraft")) return false; // c:version, c:register, fabric:*, any mod's
        String path = id.getPath();
        return !path.equals("register") && !path.equals("unregister");
    }

    /** For the self-test: told the channel of every payload held back. */
    public static java.util.function.Consumer<String> debugDropped;

    /**
     * What to send in place of an outgoing custom payload: the packet itself, a vanilla brand in
     * place of the real one, or null to drop it.
     */
    public ServerboundCustomPayloadPacket filter(ServerboundCustomPayloadPacket packet) {
        ServerboundCustomPayloadPacket out = choose(packet);
        if (out != null && debugSent != null) debugSent.accept(out.payload().type().id().toString());
        return out;
    }

    /** For the self-test: told the channel of every payload that goes out. */
    public static java.util.function.Consumer<String> debugSent;

    private ServerboundCustomPayloadPacket choose(ServerboundCustomPayloadPacket packet) {
        if (!isEnabled()) return packet;
        CustomPacketPayload payload = packet.payload();
        if (payload instanceof BrandPayload b && brand.get() && !VANILLA.equals(b.brand())) {
            return new ServerboundCustomPayloadPacket(new BrandPayload(VANILLA));
        }
        if (channels.get() && !vanillaSends(payload.type().id())) {
            if (debugDropped != null) debugDropped.accept(payload.type().id().toString());
            return null;
        }
        return packet;
    }
}
