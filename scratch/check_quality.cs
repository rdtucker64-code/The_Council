using System;
using System.Drawing;

public class CheckQuality {
    public static void Run() {
        string outDir = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00";

        using (Bitmap sq = new Bitmap(outDir + @"\preview_cropped_squircle.png")) {
            Console.WriteLine("Squircle size: " + sq.Width + "x" + sq.Height);
            Console.WriteLine("Squircle (0,0) alpha: " + sq.GetPixel(0, 0).A);
            Console.WriteLine("Squircle (96,95) (center): " + sq.GetPixel(96, 95));
        }

        using (Bitmap emb = new Bitmap(outDir + @"\preview_isolated_emblem.png")) {
            Console.WriteLine("Emblem size: " + emb.Width + "x" + emb.Height);
            Console.WriteLine("Emblem (0,0) alpha: " + emb.GetPixel(0, 0).A);
            Console.WriteLine("Emblem (70,70) (center): " + emb.GetPixel(70, 70));
        }
    }
}
