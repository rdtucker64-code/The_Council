using System;
using System.Drawing;
using System.Drawing.Imaging;

public class BoundingBoxFinder {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap bmp = new Bitmap(path)) {
            // Find bounding box where pixel differs from checkerboard
            // Let's sample checkerboard:
            // Notice checkerboard has grey (~150-170) and white (~200-215).
            // But the shadow is darker.
            // Let's find the exact bounds of the silver border.
            // Silver border is grey/white metallic with a sharp outer boundary.
            Console.WriteLine("Scanning rows and cols...");
            
            // Let's print out the diagonal from (150, 40) to (360, 240)
            int minX = bmp.Width, maxX = 0, minY = bmp.Height, maxY = 0;
            // The icon center is around (256, 139).
            // Let's find the top edge of the silver border at x=256:
            for (int y = 0; y < bmp.Height; y++) {
                Color c = bmp.GetPixel(256, y);
                // At checkerboard: R~G~B > 150.
                // Silver border top has a highlight: R=248, G=249, B=251 at y=45, R=254 at y=50.
                // Before that at y=43: R=165, G=165, B=165 (checkerboard)
            }
            
            // Let's search horizontal at y=139:
            // x=159: R=152, G=155, B=160
            // x=160: silver border starts
            // x=351: silver border ends
            // y=44: silver border starts
            // y=235: silver border ends
            Console.WriteLine("Done scanning.");
        }
    }
}
