using System;
using System.Drawing;

public class CornerMeasure {
    public static void Run() {
        string inputPath = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap src = new Bitmap(inputPath)) {
            // Let's raymarch along 45 degrees: from center (255.5, 139) towards top-right (x increases, y decreases)
            double cx = 255.5;
            double cy = 139.0;
            // Ray direction: dx = 1, dy = -1. Length = sqrt(2)
            for (double d = 80; d < 130; d += 1.0) {
                int px = (int)Math.Round(cx + d / Math.Sqrt(2));
                int py = (int)Math.Round(cy - d / Math.Sqrt(2));
                Color c = src.GetPixel(px, py);
                Console.WriteLine(string.Format("d={0:F1} (x={1}, y={2}): ({3},{4},{5})", d, px, py, c.R, c.G, c.B));
            }
        }
    }
}
