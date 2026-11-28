package fixtures.nested;

/** A top-level class with a static nested class and an inner class, each compiled to its own class file. */
public class Outer {

    public static final class Item {

        public String label() {
            return "item";
        }
    }

    public class Part {

        public int size() {
            return 2;
        }
    }

    public Item item() {
        return new Item();
    }
}
