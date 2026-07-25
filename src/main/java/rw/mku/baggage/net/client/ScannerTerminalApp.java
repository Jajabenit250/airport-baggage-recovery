package rw.mku.baggage.net.client;

import rw.mku.baggage.domain.ScanType;

import java.time.Instant;
import java.util.Scanner;

/**
 * Interactive terminal application simulating a handheld scanner / courier device.
 */
public final class ScannerTerminalApp {

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 9099;
        String deviceId = args.length > 2 ? args[2] : "HH-KGL-04";

        System.out.println("===================================================================");
        System.out.println(" HANDHELD SCANNER & COURIER TERMINAL CLIENT (" + deviceId + ")");
        System.out.println(" Connecting to " + host + ":" + port + "...");
        System.out.println("===================================================================");

        try (ScannerClient client = new ScannerClient(host, port, deviceId)) {
            client.onStatus(status -> System.out.println("[CLIENT STATUS] " + status));

            // Default login as baggage handler
            try {
                client.authenticate("j.habimana", "Baggage#2026".toCharArray());
                System.out.println("[AUTH SUCCESS] Authenticated as j.habimana");
            } catch (Exception e) {
                System.out.println("[AUTH WARN] Initial auth attempt: " + e.getMessage() + ". Terminal will queue actions offline.");
            }

            Scanner scanner = new Scanner(System.in);
            boolean running = true;

            while (running) {
                System.out.println("\nSelect Action:");
                System.out.println(" 1. Scan Bag Tag (LBN / SRT / STO / OFF)");
                System.out.println(" 2. Transfer Custody to Location");
                System.out.println(" 3. Change Login Account");
                System.out.println(" 4. Exit Terminal");
                System.out.print("> ");

                if (!scanner.hasNextLine()) break;
                String choice = scanner.nextLine().trim();

                switch (choice) {
                    case "1" -> {
                        System.out.print("Enter 10-digit Bag Tag (e.g. 0731402118): ");
                        String tag = scanner.nextLine().trim();
                        System.out.print("Scan Type (LBN/SRT/STO/OFF) [LBN]: ");
                        String st = scanner.nextLine().trim().toUpperCase();
                        if (st.isBlank()) st = "LBN";
                        System.out.print("Location Code [RAMP-01]: ");
                        String loc = scanner.nextLine().trim();
                        if (loc.isBlank()) loc = "RAMP-01";

                        try {
                            ScanType type = ScanType.valueOf(st);
                            var reply = client.scan(tag, type, loc, Instant.now());
                            System.out.println("✓ SCAN RECORDED: " + reply);
                        } catch (Exception ex) {
                            System.out.println("✗ SCAN FAILED: " + ex.getMessage());
                        }
                    }
                    case "2" -> {
                        System.out.print("Enter Case Reference (e.g. KGL-2026-000001): ");
                        String ref = scanner.nextLine().trim();
                        System.out.print("Target Location Code [STORE-A2]: ");
                        String loc = scanner.nextLine().trim();
                        if (loc.isBlank()) loc = "STORE-A2";

                        try {
                            var reply = client.transferCustody(ref, loc, "Accepted via Scanner Terminal", "Handheld transfer", null);
                            System.out.println("✓ CUSTODY TRANSFERRED: " + reply);
                        } catch (Exception ex) {
                            System.out.println("✗ TRANSFER FAILED: " + ex.getMessage());
                        }
                    }
                    case "3" -> {
                        System.out.print("Username: ");
                        String user = scanner.nextLine().trim();
                        System.out.print("Password: ");
                        String pass = scanner.nextLine().trim();
                        try {
                            client.authenticate(user, pass.toCharArray());
                            System.out.println("✓ Authenticated as " + user);
                        } catch (Exception ex) {
                            System.out.println("✗ Auth failed: " + ex.getMessage());
                        }
                    }
                    case "4" -> running = false;
                    default -> System.out.println("Invalid option.");
                }
            }
        } catch (Exception e) {
            System.err.println("Terminal error: " + e.getMessage());
        }
    }
}
