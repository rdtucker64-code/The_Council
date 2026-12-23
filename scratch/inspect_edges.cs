using System;
using System.Drawing;

public class InspectEdges {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\preview_cropped_squircle.png";
        using (Bitmap bmp = new Bitmap(path)) {
            // Check along top edge (y=0, 1, 2)
            Console.WriteLine("Top edge y=0:");
            for (int x = 40; x < bmp.Width - 40; x += 20) {
                Color c = bmp.GetPixel(x, 0);
                Console.WriteLine(string.Format("x={0}: A={1} R={2} G={3} B={4}", x, c.A, c.R, c.G, c.B));
            }
            Console.WriteLine("Bottom edge y=" + (bmp.Height - 1) + ":");
            for (int x = 40; x < bmp.Width - 40; x += 20) {
                Color c = bmp.GetPixel(x, bmp.Height - 1);
                Console.WriteLine(string.Format("x={0}: A={1} R={2} G={3} B={4}", x, c.A, c.R, c.G, c.B));
            }
            Console.WriteLine("Left edge x=0:");
            for (int y = 40; y < bmp.Height - 40; y += 20) {
                Color c = bmp.GetPixel(0, y);
                Console.WriteLine(string.Format("y={0}: A={1} R={2} G={3} B={4}", y, c.A, c.R, c.G, c.B));
            }
            Console.WriteLine("Right edge x=" + (bmp.Width - 1) + ":");
            for (int y = 40; y < bmp.Height - 40; y += 20) {
                Color c = bmp.GetPixel(bmp.Width - 1, y);
                Console.WriteLine(string.Format("y={0}: A={1} R={2} G={3} B={4}", y, c.A, c.R, c.G, c.B));
            }
        }
    }
}
