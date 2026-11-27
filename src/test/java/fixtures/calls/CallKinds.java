package fixtures.calls;

/** One method per invocation instruction, so each classification can be asserted in isolation. */
public class CallKinds extends BaseKinds {

    public static int helper() {
        return 1;
    }

    public int staticCall() {
        return helper();
    }

    public Object specialCall() {
        return new StringBuilder();
    }

    public int virtualCall(StringBuilder builder) {
        return builder.length();
    }

    public void interfaceCall(Runnable runnable) {
        runnable.run();
    }

    public Runnable lambdaCall() {
        return () -> helper();
    }

    public String inheritedCall() {
        return this.inherited();
    }
}
