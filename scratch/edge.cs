using System;
using System.Drawing;

public class EdgeFinder {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap bmp = new Bitmap(path)) {
            // Horizontal across center Y=139
            int y = 139;
            for (int x = 150; x <= 165; x++) {
                Color c = bmp.GetPixel(x, y);
                Console.WriteLine(string.Format("Left x={0}: ({1},{2},{3})", x, c.R, c.G, c.B));
            }
            for (int x = 345; x <= 360; x++) {
                Color c = bmp.GetPixel(x, y);
                Console.WriteLine(string.Format("Right x={0}: ({1},{2},{3})", x, c.R, c.G, c.B));
            }

            int xCenter = 256;
            for (int yCoord = 38; yCoord <= 50; yCoord++) {
                Color c = bmp.GetPixel(xCenter, yCoord);
                Console.WriteLine(string.Format("Top y={0}: ({1},{2},{3})", yCoord, c.R, c.G, c.B));
            }
            for (int yCoord = 225; yCoord <= 240; yCoord++) {
                Color c = bmp.GetPixel(xCenter, yCoord);
                Console.WriteLine(string.Format("Bottom y={0}: ({1},{2},{3})", yCoord, c.R, c.G, c.B));
            }
        }
    }
}
