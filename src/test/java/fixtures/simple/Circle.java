package fixtures.simple;

public class Circle implements Shape, Comparable<Circle> {

    public static final String KIND = "circle";

    private final double radius;
    protected volatile int revision;

    public Circle(double radius) {
        this.radius = radius;
    }

    @Override
    public double area() {
        return Math.PI * radius * radius;
    }

    @Override
    public String name() {
        return KIND;
    }

    public Circle scale(double factor) {
        return new Circle(radius * factor);
    }

    public Circle scale(int factor) {
        return scale((double) factor);
    }

    public Circle scale(double factor, double offset) {
        return new Circle(radius * factor + offset);
    }

    public void validate() throws IllegalStateException {
        if (radius < 0) {
            throw new IllegalStateException("negative radius");
        }
    }

    @Override
    public int compareTo(Circle other) {
        return Double.compare(radius, other.radius);
    }
}
