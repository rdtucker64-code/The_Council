using System;
using System.Drawing;
using System.Drawing.Imaging;

public class Analyze {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap bmp = new Bitmap(path)) {
            Console.WriteLine("Image size: " + bmp.Width + "x" + bmp.Height);
            // Check center pixel
            Color center = bmp.GetPixel(bmp.Width / 2, bmp.Height / 2);
            Console.WriteLine("Center color: " + center);

            // Let's find bounding box of non-checkerboard pixels.
            // Checkerboard consists of light grey and white pixels (around RGB 180-240 or so)
            // Let's sample top-left pixel (0, 0)
            Console.WriteLine("Top-left (0,0): " + bmp.GetPixel(0, 0));
            Console.WriteLine("Top-left (10,10): " + bmp.GetPixel(10, 10));
            Console.WriteLine("Pixel (150, 140): " + bmp.GetPixel(150, 140));
            Console.WriteLine("Pixel (256, 140): " + bmp.GetPixel(256, 140));
        }
    }
}
