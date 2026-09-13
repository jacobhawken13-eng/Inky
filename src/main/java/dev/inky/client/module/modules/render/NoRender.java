package dev.inky.client.module.modules.render;

import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;

/** Suppresses assorted visual effects. Read by the render mixins. */
public class NoRender extends Module {

    public static NoRender INSTANCE;

    public final BooleanSetting hurtCam = register(new BooleanSetting("No Hurt Cam", "Remove the damage tilt", true));
    public final BooleanSetting viewBob = register(new BooleanSetting("No View Bob", "Remove walking bob", true));
    public final BooleanSetting weather = register(new BooleanSetting("No Weather", "Hide rain and snow", true));
    public final BooleanSetting fire    = register(new BooleanSetting("No Fire Overlay", "Hide the fire overlay", true));

    public NoRender() {
        super("NoRender", "Hides distracting visual effects", Category.RENDER);
        INSTANCE = this;
    }

    public boolean noHurtCam() { return isEnabled() && hurtCam.get(); }
    public boolean noViewBob() { return isEnabled() && viewBob.get(); }
    public boolean noWeather() { return isEnabled() && weather.get(); }
    public boolean noFire()    { return isEnabled() && fire.get(); }
}
