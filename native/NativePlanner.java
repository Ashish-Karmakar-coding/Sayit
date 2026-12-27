package org.quicknotes.pocket;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

// Standalone JNI check with the same signatures as LocalPlanner.kt, outside the app.
public class NativePlanner {
    native boolean supported();
    native byte[] infer(byte[] path, byte[] input, int threads);
    native void release();
    public static void main(String[] args) throws Exception {
        System.load(args[0]);
        NativePlanner engine = new NativePlanner();
        if (!engine.supported()) throw new IllegalStateException("ARM dot product unavailable");
        byte[] model = args[1].getBytes(StandardCharsets.UTF_8);
        long start = System.nanoTime();
        if (engine.infer(model, new byte[0], 4) == null) throw new IllegalStateException("load failed");
        System.out.println("load\t" + (System.nanoTime()-start)/1000000);
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        String text;
        while ((text = reader.readLine()) != null) {
            start = System.nanoTime();
            byte[] output = engine.infer(model,text.getBytes(StandardCharsets.UTF_8),4);
            System.out.println((System.nanoTime()-start)/1000000 + "\t0\t" + new String(output, StandardCharsets.UTF_8));
        }
        engine.release();
    }
}
