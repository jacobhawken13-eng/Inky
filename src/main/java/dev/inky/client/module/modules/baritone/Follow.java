package dev.inky.client.module.modules.baritone;

import dev.inky.client.baritone.BaritoneBridge;
import dev.inky.client.core.FriendManager;
import dev.inky.client.core.setting.EnumSetting;
import dev.inky.client.core.setting.NumberSetting;

import java.util.Set;

/** Follows players, only your friends, or nearby mobs, staying within the distance you set. */
public class Follow extends BaritoneTask {

    public enum Who { PLAYERS, FRIENDS, MOBS }

    public final EnumSetting<Who> who = register(new EnumSetting<>("Follow",
        "Players follows the nearest player, Friends only people on your friends list, Mobs the nearest mob or animal", Who.PLAYERS));
    public final NumberSetting<Integer> distance = register(new NumberSetting<>("Distance",
        "How close to stay, in blocks", 3, 1, 32));

    public Follow() {
        super("Follow", "Follows players, your friends or mobs");
    }

    @Override
    protected String command() {
        BaritoneBridge.set("followRadius", distance.asInt());
        return switch (who.getValue()) {
            case PLAYERS -> "follow players";
            case MOBS -> "follow entities";
            case FRIENDS -> {
                Set<String> friends = FriendManager.INSTANCE.all();
                if (friends.isEmpty()) {
                    note("Follow: your friends list is empty (.friend add <name>)");
                    yield null;
                }
                yield "follow player " + String.join(" ", friends);
            }
        };
    }

    @Override
    protected String processGetter() {
        return "getFollowProcess";
    }

    @Override
    protected boolean finishes() {
        return false;
    }
}
