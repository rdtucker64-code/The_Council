using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;

public class PreviewGenerator {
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
            int cropX = 160;
            int cropY = 44;
            int cropW = 192;
            int cropH = 191;

            // 1. High-precision cutout of squircle with silver border on transparent background
            Bitmap squircle = new Bitmap(cropW, cropH, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(squircle)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                using (GraphicsPath path = CreateRoundedRect(new RectangleF(0f, 0f, cropW, cropH), 38f)) {
                    g.SetClip(path);
                    g.DrawImage(src, new Rectangle(0, 0, cropW, cropH), new Rectangle(cropX, cropY, cropW, cropH), GraphicsUnit.Pixel);
                }
            }
            squircle.Save(outDir + @"\preview_cropped_squircle.png", ImageFormat.Png);

            // 2. High-precision cutout of the emblem alone (the 3 figures + red glow)
            // Center in src is (255.5, 139.0)
            // Emblem radius is ~68 px.
            // Let's create a transparent emblem where dark pixels outside the red glow fade to transparent
            // Let's first inspect emblem bounds: (255.5, 139.0), radius 68.
            int r = 70;
            int emblemSize = r * 2;
            Bitmap emblem = new Bitmap(emblemSize, emblemSize, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(emblem)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                using (GraphicsPath path = new GraphicsPath()) {
                    path.AddEllipse(0, 0, emblemSize, emblemSize);
                    g.SetClip(path);
                    g.DrawImage(src, 
                        new Rectangle(0, 0, emblemSize, emblemSize),
                        new Rectangle((int)Math.Round(255.5 - r), (int)Math.Round(139.0 - r), emblemSize, emblemSize),
                        GraphicsUnit.Pixel);
                }
            }
            emblem.Save(outDir + @"\preview_isolated_emblem.png", ImageFormat.Png);

            // 3. 512x512 Master Adaptive Foreground & Background
            // Safe zone in 512x512 is central 340x340 (66%-72%)
            // Let's render Option A: Emblem centered in 512x512 on transparent background
            Bitmap fgOptionA = new Bitmap(512, 512, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(fgOptionA)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                // Fit emblem into 340x340 centered
                int targetSize = 340;
                int targetOffset = (512 - targetSize) / 2;
                g.DrawImage(emblem, new Rectangle(targetOffset, targetOffset, targetSize, targetSize));
            }
            fgOptionA.Save(outDir + @"\preview_fg_emblem.png", ImageFormat.Png);

            // Option B: Squircle centered in 512x512
            Bitmap fgOptionB = new Bitmap(512, 512, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(fgOptionB)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                int targetSize = 380;
                int targetOffset = (512 - targetSize) / 2;
                g.DrawImage(squircle, new Rectangle(targetOffset, targetOffset, targetSize, targetSize));
            }
            fgOptionB.Save(outDir + @"\preview_fg_squircle.png", ImageFormat.Png);

            // Option C: Full edge-to-edge icon with dark background (#13151b) and emblem centered
            Bitmap fullSquare = new Bitmap(512, 512, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(fullSquare)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                Color bg = Color.FromArgb(255, 19, 21, 27); // #13151b
                using (Brush b = new SolidBrush(bg)) {
                    g.FillRectangle(b, 0, 0, 512, 512);
                }
                int targetSize = 380;
                int targetOffset = (512 - targetSize) / 2;
                g.DrawImage(emblem, new Rectangle(targetOffset, targetOffset, targetSize, targetSize));
            }
            fullSquare.Save(outDir + @"\preview_full_square.png", ImageFormat.Png);

            // Full Circle version (simulating Pixel launcher)
            Bitmap fullCircle = new Bitmap(512, 512, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(fullCircle)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                using (GraphicsPath path = new GraphicsPath()) {
                    path.AddEllipse(4, 4, 504, 504);
                    g.SetClip(path);
                    Color bg = Color.FromArgb(255, 19, 21, 27);
                    using (Brush b = new SolidBrush(bg)) {
                        g.FillRectangle(b, 0, 0, 512, 512);
                    }
                    int targetSize = 380;
                    int targetOffset = (512 - targetSize) / 2;
                    g.DrawImage(emblem, new Rectangle(targetOffset, targetOffset, targetSize, targetSize));
                }
            }
            fullCircle.Save(outDir + @"\preview_full_circle.png", ImageFormat.Png);

            Console.WriteLine("All previews generated successfully.");
        }
    }
}
