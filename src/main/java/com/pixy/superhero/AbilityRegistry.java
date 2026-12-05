package com.pixy.superhero;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

public final class AbilityRegistry {
    private static final Map<String, Ability> ABILITIES = new LinkedHashMap<>();

    private AbilityRegistry() {}

    public static void register(Ability ability) { ABILITIES.put(ability.id(), ability); }
    public static Ability get(String id) { return ABILITIES.get(id); }
    public static Collection<Ability> all() { return ABILITIES.values(); }
}
