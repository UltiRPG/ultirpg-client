package com.ultirpg.client.enhance;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Small squares that fly over the stage. Times are milliseconds since the motion started. */
final class ForgeSparks {

    /** Colors of a spark from its birth to its end. */
    static final int[] GOLD = {0xFFFFFF, 0xFFF3B0, 0xFFD76A, 0xDBA94A};

    record Spark(int born, float x, float y, float speedX, float speedY, float gravity, int life, int size,
                 int[] colors) {
    }

    private final List<Spark> sparks = new ArrayList<>();

    void add(Spark spark) {
        sparks.add(spark);
    }

    void clear() {
        sparks.clear();
    }

    /** A ring and rising glitter around the slot on the anvil. */
    void celebrate(int born, Random random) {
        float middle = EnhanceStage.SLOT_Y + EnhanceStage.SLOT_SIZE / 2f;
        for (int i = 0; i < 36; i++) { // a ring that opens evenly
            double direction = Math.PI * 2 * i / 36;
            add(new Spark(born, EnhanceStage.WIDTH / 2f, middle, (float) Math.cos(direction) * 130,
                    (float) Math.sin(direction) * 130, 0, 480, 2, GOLD));
        }
        for (int i = 0; i < 34; i++) { // glitter that keeps rising
            add(new Spark(born + random.nextInt(100, 900), EnhanceStage.WIDTH / 2f + random.nextFloat(-42, 42),
                    middle + random.nextFloat(-6, 34), random.nextFloat(-6, 6), random.nextFloat(-62, -26), 0,
                    random.nextInt(500, 800), 2, GOLD));
        }
    }

    void draw(DrawContext context, int time) {
        MatrixStack matrices = context.getMatrices();
        for (Spark spark : sparks) {
            float age = (time - spark.born) / (float) spark.life;
            if (age < 0 || age >= 1) {
                continue;
            }
            float seconds = (time - spark.born) / 1000f;
            int rgb = spark.colors[(int) (age * spark.colors.length)];
            int alpha = Math.round(255 * Math.min(1, 2 * (1 - age)));
            matrices.push();
            matrices.translate(spark.x + spark.speedX * seconds,
                    spark.y + spark.speedY * seconds + spark.gravity * seconds * seconds, 0);
            context.fill(-1, -1, spark.size - 1, spark.size - 1, alpha << 24 | rgb);
            matrices.pop();
        }
    }
}
