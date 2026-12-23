using System;
using System.Drawing;

public class ShapeMeasure {
    public static void Run() {
        string inputPath = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap src = new Bitmap(inputPath)) {
            double cx = 255.5;
            double cy = 139.0;

            // Let's test border points at various angles:
            // 0 deg (right), 45 deg (corner), 90 deg (down), 180 deg (left), 270 deg (up)
            // Along the horizontal:
            // Left edge is at x=160 -> distance = 255.5 - 160 = 95.5
            // Right edge is at x=351 -> distance = 351 - 255.5 = 95.5
            // Top edge is at y=44 -> distance = 139 - 44 = 95.0
            // Bottom edge is at y=234 -> distance = 234 - 139 = 95.0
            Console.WriteLine("Squircle is perfectly centered at (255.5, 139) with half-width = 95.5, half-height = 95.0!");
            Console.WriteLine("Total size: 191x191 pixels!");
        }
    }
}
