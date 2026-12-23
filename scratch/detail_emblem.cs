using System;
using System.Drawing;

public class DetailEmblem {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap bmp = new Bitmap(path)) {
            // Check corner of dark area
            Console.WriteLine("Dark area corner (175, 60): " + bmp.GetPixel(175, 60));
            Console.WriteLine("Dark area corner (335, 60): " + bmp.GetPixel(335, 60));
            Console.WriteLine("Dark area corner (175, 220): " + bmp.GetPixel(175, 220));
            Console.WriteLine("Dark area corner (335, 220): " + bmp.GetPixel(335, 220));
            Console.WriteLine("Near emblem top (256, 65): " + bmp.GetPixel(256, 65));
            Console.WriteLine("Emblem top red (256, 73): " + bmp.GetPixel(256, 73));
            Console.WriteLine("Emblem bottom red (256, 206): " + bmp.GetPixel(256, 206));
            Console.WriteLine("Emblem left red (188, 139): " + bmp.GetPixel(188, 139));
            Console.WriteLine("Emblem right red (322, 139): " + bmp.GetPixel(322, 139));
        }
    }
}
