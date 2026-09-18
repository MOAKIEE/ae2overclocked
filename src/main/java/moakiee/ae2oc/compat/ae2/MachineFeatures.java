package moakiee.ae2oc.compat.ae2;

public interface MachineFeatures {
    default void ae2oc$refreshEnergy() {}
    default void ae2oc$refreshCapacity() {}
    /** Called after the complete host NBT, including its upgrade inventory, has been loaded. */
    default void ae2oc$restoreLoadedEnergy() {}
}
