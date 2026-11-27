package fixtures.meta;

@Rich(numbers = {1, 2, 3}, letter = 'x', type = String.class, names = {"a", "b"},
        state = Thread.State.BLOCKED, nested = @Deprecated(since = "9"))
public class RichUser {

    public Class<?> literal() {
        return java.util.ArrayList.class;
    }
}
