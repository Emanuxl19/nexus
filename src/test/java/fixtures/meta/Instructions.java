package fixtures.meta;

/** One method per instruction family that the other fixtures do not reach. */
public class Instructions {

    @Deprecated
    public int marked;

    public int dense(int key) {
        switch (key) {
            case 1:
                return 10;
            case 2:
                return 20;
            case 3:
                return 30;
            default:
                return 0;
        }
    }

    public int sparse(int key) {
        switch (key) {
            case 1:
                return 1;
            case 1000:
                return 2;
            case 100000:
                return 3;
            default:
                return 0;
        }
    }

    public java.util.BitSet[][] grid() {
        return new java.util.BitSet[100][2];
    }

    public int loop(int n) {
        int total = 0;
        for (int i = 0; i < n; i++) {
            total += 2;
        }
        return total;
    }

    public String guarded(Object value) {
        try {
            return "v=" + value;
        } finally {
            marked++;
        }
    }

    public String first() {
        return "first literal";
    }

    public String second() {
        return "second literal";
    }
}
