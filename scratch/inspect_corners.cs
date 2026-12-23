using System;
using System.Drawing;

public class InspectCorners {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\preview_cropped_squircle.png";
        using (Bitmap bmp = new Bitmap(path)) {
            // Check top-left corner diagonal from (0,0) to (40,40)
            Console.WriteLine("Top-left diagonal:");
            for (int i = 0; i < 35; i += 3) {
                Color c = bmp.GetPixel(i, i);
                Console.WriteLine(string.Format("({0},{0}): A={1} R={2} G={3} B={4}", i, c.A, c.R, c.G, c.B));
            }

            Console.WriteLine("Bottom-left diagonal:");
            for (int i = 0; i < 35; i += 3) {
                Color c = bmp.GetPixel(i, bmp.Height - 1 - i);
                Console.WriteLine(string.Format("({0},{1}): A={2} R={3} G={4} B={5}", i, bmp.Height - 1 - i, c.A, c.R, c.G, c.B));
            }
        }
    }
}
