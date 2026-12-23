using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;

public class Extractor {
    public static GraphicsPath CreateRoundedRect(RectangleF rect, float radius) {
        GraphicsPath path = new GraphicsPath();
        float d = radius * 2f;
        path.AddArc(rect.X, rect.Y, d, d, 180, 90);
        path.AddArc(rect.Right - d, rect.Y, d, d, 270, 90);
        path.AddArc(rect.Right - d, rect.Bottom - d, d, d, 0, 90);
        path.AddArc(rect.X, rect.Bottom - d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }

    public static void Run() {
        string inputPath = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00\.user_uploaded\media_1794799182560_dfbd35be.jpg";
        string outDir = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00";

        using (Bitmap src = new Bitmap(inputPath)) {
            // 1. Precise squircle crop:
            // Centered at cx = 255.5, cy = 139.0.
            // Width = 191, Height = 191.
            // Outer silver border rect:
            // X: [160, 351] -> 192 px wide
            // Y: [44, 234] -> 191 px high
            int cropX = 160;
            int cropY = 44;
            int cropW = 192;
            int cropH = 191;

            Bitmap squircle = new Bitmap(cropW, cropH, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(squircle)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                // Rounded rectangle mask with radius ~32
                using (GraphicsPath clipPath = CreateRoundedRect(new RectangleF(0.5f, 0.5f, cropW - 1f, cropH - 1f), 34f)) {
                    g.SetClip(clipPath);
                    g.DrawImage(src, new Rectangle(0, 0, cropW, cropH), new Rectangle(cropX, cropY, cropW, cropH), GraphicsUnit.Pixel);
                }
            }
            squircle.Save(outDir + @"\squircle_icon.png", ImageFormat.Png);
            Console.WriteLine("Saved squircle_icon.png");

            // 2. Emblem crop (circular emblem with red glow)
            // Center is (255.5, 139.5).
            // Emblem diameter is ~140 px.
            int emblemRadius = 72; // radius ~72 px
            int emblemSize = emblemRadius * 2;
            Bitmap emblem = new Bitmap(emblemSize, emblemSize, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(emblem)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                using (GraphicsPath clipPath = new GraphicsPath()) {
                    clipPath.AddEllipse(0, 0, emblemSize, emblemSize);
                    g.SetClip(clipPath);
                    g.DrawImage(src, 
                        new Rectangle(0, 0, emblemSize, emblemSize), 
                        new Rectangle((int)(255.5 - emblemRadius), (int)(139.5 - emblemRadius), emblemSize, emblemSize), 
                        GraphicsUnit.Pixel);
                }
            }
            emblem.Save(outDir + @"\emblem_circle.png", ImageFormat.Png);
            Console.WriteLine("Saved emblem_circle.png");
        }
    }
}
