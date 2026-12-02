package hauraddon.accessor;

public interface MinecraftAccessor {
    // startAttack returns boolean in 1.21.x / 26.1
    boolean invokeStartAttack();
    void invokeContinueAttack(boolean breaking);
}