using System;
using System.Drawing;

public class RadiusCheck {
    public static void Run() {
        string inputPath = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap src = new Bitmap(inputPath)) {
            // Check top-left corner curve
            // The top edge is y=44. The left edge is x=160.
            // If radius is R, the corner arc is in [160, 160 + R] x [44, 44 + R].
            // At x=170 (10 px from left), what is the top edge Y?
            for (int x = 160; x <= 195; x += 5) {
                // Find first pixel where brightness indicates silver border
                for (int y = 40; y <= 70; y++) {
                    Color c = src.GetPixel(x, y);
                    // Checkerboard is ~160-210 grey.
                    // Shadow is ~80-140.
                    // Silver border highlight is > 220 at top!
                    if (c.R > 215 && c.G > 215 && c.B > 220) {
                        Console.WriteLine(string.Format("x={0}: top highlight at y={1} ({2},{3},{4})", x, y, c.R, c.G, c.B));
                        break;
                    }
                }
            }
        }
    }
}
