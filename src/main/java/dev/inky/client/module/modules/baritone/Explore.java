package dev.inky.client.module.modules.baritone;

/** Walks outward from where you are into chunks you have not seen, for loading terrain or finding things. */
public class Explore extends BaritoneTask {

    public Explore() {
        super("Explore", "Walks outward into chunks you have not explored yet");
    }

    @Override
    protected String command() {
        return "explore";
    }

    @Override
    protected String processGetter() {
        return "getExploreProcess";
    }

    @Override
    protected boolean finishes() {
        return false;
    }
}
