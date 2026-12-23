using System;
using System.Drawing;

public class EmblemBounds {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap bmp = new Bitmap(path)) {
            // Find bounds of the emblem inside the dark area (x in [170, 340], y in [55, 225])
            // The emblem has non-dark pixels (either red or grey or white)
            // The background color of the dark area is very dark: R < 25, G < 25, B < 30.
            // Let's find min/max where R > 30 or G > 30 or B > 35.
            int minX = 999, maxX = 0, minY = 999, maxY = 0;
            for (int y = 55; y <= 225; y++) {
                for (int x = 170; x <= 340; x++) {
                    Color c = bmp.GetPixel(x, y);
                    // Check if it's emblem (red glow or figure highlight)
                    if (c.R > 25 || c.G > 25 || c.B > 32) {
                        if (x < minX) minX = x;
                        if (x > maxX) maxX = x;
                        if (y < minY) minY = y;
                        if (y > maxY) maxY = y;
                    }
                }
            }
            Console.WriteLine(string.Format("Emblem bounds: X=[{0}, {1}] (w={2}), Y=[{3}, {4}] (h={5})",
                minX, maxX, maxX - minX + 1, minY, maxY, maxY - minY + 1));
        }
    }
}
