package android.hardware;

public class ConsumerIrManager {
    public boolean hasIrEmitter() { return false; }
    public void transmit(int carrierFrequency, int[] pattern) {}
}
