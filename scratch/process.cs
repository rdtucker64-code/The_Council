using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;

public class ImageProcessor {
    public static void Run() {
        string inputPath = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap src = new Bitmap(inputPath)) {
            Console.WriteLine("Source loaded: " + src.Width + "x" + src.Height);
        }
    }
}
