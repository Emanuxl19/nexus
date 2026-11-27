package fixtures.simple;

import java.util.ArrayList;
import java.util.List;

public final class ShapeRegistry {

    private final List<Shape> shapes = new ArrayList<>();

    public static ShapeRegistry create() {
        return new ShapeRegistry();
    }

    public void register(Shape shape) {
        shapes.add(shape);
    }

    public double total() {
        return shapes.stream().mapToDouble(shape -> shape.area()).sum();
    }
}
