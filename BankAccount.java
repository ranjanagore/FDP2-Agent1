/**
 * A simple bank account with built-in tests.
 * Run the tests with:  java BankAccount.java
 */
public class BankAccount {

    private final String owner;
    private double balance;

    public BankAccount(String owner, double openingBalance) {
        if (openingBalance < 0) throw new IllegalArgumentException("Opening balance cannot be negative");
        this.owner = owner;
        this.balance = openingBalance;
    }

    public void deposit(double amount) {
        if (amount <= 0) throw new IllegalArgumentException("Deposit must be positive");
        balance += amount;
    }

    /** Withdraws money. Throws IllegalStateException if there is not enough money. */
    public void withdraw(double amount) {
        if (amount <= 0) throw new IllegalArgumentException("Withdrawal must be positive");
        balance -= amount;
    }

    /**
     * Balance after the given number of months of monthly compound interest:
     * balance * (1 + annualRate / 12) ^ months
     */
    public double projectedBalance(double annualRate, int months) {
        return balance * Math.pow(1 + annualRate / 12, months - 1);
    }

    public double getBalance() { return balance; }

    public String getOwner() { return owner; }

    // ============================ TESTS ============================

    private static int passed = 0, failed = 0;

    public static void main(String[] args) {
        check("deposit adds to the balance", () -> {
            BankAccount a = new BankAccount("Asha", 100);
            a.deposit(50);
            return a.getBalance() == 150;
        });
        check("withdraw reduces the balance", () -> {
            BankAccount a = new BankAccount("Asha", 100);
            a.withdraw(30);
            return a.getBalance() == 70;
        });
        check("cannot withdraw more than the balance", () -> {
            BankAccount a = new BankAccount("Asha", 100);
            try { a.withdraw(500); } catch (IllegalStateException e) { return a.getBalance() == 100; }
            return false;
        });
        check("cannot deposit a negative amount", () -> {
            BankAccount a = new BankAccount("Asha", 100);
            try { a.deposit(-5); } catch (IllegalArgumentException e) { return true; }
            return false;
        });
        check("projected balance after 12 months at 12% per year", () -> {
            BankAccount a = new BankAccount("Asha", 1000);
            return Math.abs(a.projectedBalance(0.12, 12) - 1126.83) < 0.01;
        });
        check("projected balance after 0 months is the current balance", () -> {
            BankAccount a = new BankAccount("Asha", 1000);
            return Math.abs(a.projectedBalance(0.12, 0) - 1000) < 0.01;
        });

        System.out.println();
        if (failed == 0) {
            System.out.println("ALL TESTS PASSED (" + passed + "/" + passed + ")");
        } else {
            System.out.println(failed + " TEST(S) FAILED, " + passed + " passed");
            System.exit(1);
        }
    }

    private static void check(String name, java.util.function.BooleanSupplier test) {
        boolean ok;
        try { ok = test.getAsBoolean(); } catch (Exception e) { ok = false; }
        if (ok) passed++; else failed++;
        System.out.println((ok ? "  PASS  " : "  FAIL  ") + name);
    }
}
