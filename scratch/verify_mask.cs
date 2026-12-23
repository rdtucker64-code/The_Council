using System;
using System.Drawing;

public class VerifyMask {
    public static void Run() {
        string dir = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00";
        using (Bitmap bmp = new Bitmap(dir + @"\squircle_icon.png")) {
            Console.WriteLine("Squircle size: " + bmp.Width + "x" + bmp.Height);
            // Check top middle
            Console.WriteLine("Pixel (96, 0): " + bmp.GetPixel(96, 0));
            Console.WriteLine("Pixel (96, 2): " + bmp.GetPixel(96, 2));
            Console.WriteLine("Pixel (0, 96): " + bmp.GetPixel(0, 96));
            Console.WriteLine("Pixel (2, 96): " + bmp.GetPixel(2, 96));
            Console.WriteLine("Pixel (191, 96): " + bmp.GetPixel(191, 96));
            Console.WriteLine("Pixel (96, 190): " + bmp.GetPixel(96, 190));
            // Check corners
            Console.WriteLine("Corner (0, 0): " + bmp.GetPixel(0, 0));
            Console.WriteLine("Corner (10, 10): " + bmp.GetPixel(10, 10));
            Console.WriteLine("Corner (20, 20): " + bmp.GetPixel(20, 20));
            Console.WriteLine("Corner (30, 30): " + bmp.GetPixel(30, 30));
        }
    }
}
