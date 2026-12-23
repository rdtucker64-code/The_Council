using System;
using System.Drawing;

public class Slice {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap bmp = new Bitmap(path)) {
            int cy = bmp.Height / 2; // 139
            int cx = bmp.Width / 2;  // 256

            // Horizontal slice at cy
            Console.WriteLine("Horizontal slice at y=" + cy);
            for (int x = 140; x < 370; x += 5) {
                Color c = bmp.GetPixel(x, cy);
                Console.WriteLine("x=" + x + ": R=" + c.R + " G=" + c.G + " B=" + c.B);
            }

            // Vertical slice at cx
            Console.WriteLine("Vertical slice at x=" + cx);
            for (int y = 20; y < 260; y += 5) {
                Color c = bmp.GetPixel(cx, y);
                Console.WriteLine("y=" + y + ": R=" + c.R + " G=" + c.G + " B=" + c.B);
            }
        }
    }
}
