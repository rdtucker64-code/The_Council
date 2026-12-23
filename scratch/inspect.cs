using System;
using System.Drawing;
using System.Drawing.Imaging;

public class ImgInfo {
    public static void Run() {
        string path = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        using (Bitmap bmp = new Bitmap(path)) {
            Console.WriteLine("Width: " + bmp.Width + ", Height: " + bmp.Height);
        }
    }
}
