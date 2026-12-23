using System;
using System.IO;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;

public class IconGenerator {
    private static GraphicsPath CreateRoundedRect(RectangleF rect, float radius) {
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
        string artifactDir = @"C:\Users\rdtuc\.gemini\antigravity\brain\1f5bcecb-6ccb-4c35-a20a-aeaa007bef00";
        string resDir = @"D:\AndroidStudioProjects\campfire\app\src\main\res";

        using (Bitmap src = new Bitmap(inputPath)) {
            // Source coordinates:
            // Center is (255.5, 139.0)
            // Squircle bounds: X in [160, 351] (w=192), Y in [43, 234] (h=192)
            int cropX = 160;
            int cropY = 43;
            int cropSize = 192;

            // 1. Master Squircle Icon with transparent background
            Bitmap masterSquircle = new Bitmap(cropSize, cropSize, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(masterSquircle)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                using (GraphicsPath path = CreateRoundedRect(new RectangleF(0.5f, 0.5f, cropSize - 1f, cropSize - 1f), 38f)) {
                    g.SetClip(path);
                    g.DrawImage(src, new Rectangle(0, 0, cropSize, cropSize), new Rectangle(cropX, cropY, cropSize, cropSize), GraphicsUnit.Pixel);
                }
            }

            // High-res 512x512 master squircle
            Bitmap masterSquircle512 = new Bitmap(512, 512, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(masterSquircle512)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                g.DrawImage(masterSquircle, new Rectangle(0, 0, 512, 512));
            }
            masterSquircle512.Save(Path.Combine(artifactDir, "app_icon_squircle_512.png"), ImageFormat.Png);
            masterSquircle512.Save(Path.Combine(resDir, "drawable", "app_icon_squircle.png"), ImageFormat.Png);

            // 2. Master Emblem (isolated hooded figures with red glow, transparent outside)
            // Center is (255.5, 139.0), radius = 70 (diameter = 140)
            int r = 70;
            int emblemSize = r * 2;
            Bitmap emblem = new Bitmap(emblemSize, emblemSize, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(emblem)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                using (GraphicsPath path = new GraphicsPath()) {
                    path.AddEllipse(0.5f, 0.5f, emblemSize - 1f, emblemSize - 1f);
                    g.SetClip(path);
                    g.DrawImage(src, 
                        new Rectangle(0, 0, emblemSize, emblemSize),
                        new Rectangle((int)Math.Round(255.5 - r), (int)Math.Round(139.0 - r), emblemSize, emblemSize),
                        GraphicsUnit.Pixel);
                }
            }

            // High-res 512x512 master emblem
            Bitmap masterEmblem512 = new Bitmap(512, 512, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(masterEmblem512)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                g.DrawImage(emblem, new Rectangle(0, 0, 512, 512));
            }
            masterEmblem512.Save(Path.Combine(artifactDir, "app_icon_emblem_512.png"), ImageFormat.Png);
            masterEmblem512.Save(Path.Combine(resDir, "drawable", "app_icon_emblem.png"), ImageFormat.Png);

            // 3. Round Master Icon (Dark background #13151B + Emblem centered)
            Bitmap masterRound512 = new Bitmap(512, 512, PixelFormat.Format32bppArgb);
            using (Graphics g = Graphics.FromImage(masterRound512)) {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;

                using (GraphicsPath path = new GraphicsPath()) {
                    path.AddEllipse(2, 2, 508, 508);
                    g.SetClip(path);
                    using (Brush b = new SolidBrush(Color.FromArgb(255, 19, 21, 27))) {
                        g.FillRectangle(b, 0, 0, 512, 512);
                    }
                    // Emblem occupies ~74% of the circle
                    int embW = 380;
                    int embOffset = (512 - embW) / 2;
                    g.DrawImage(emblem, new Rectangle(embOffset, embOffset, embW, embW));
                }
            }
            masterRound512.Save(Path.Combine(artifactDir, "app_icon_round_512.png"), ImageFormat.Png);

            // 4. Generate all mipmap densities
            // Densities: mdpi (48, adaptive 108), hdpi (72, adaptive 162), xhdpi (96, adaptive 216),
            //            xxhdpi (144, adaptive 324), xxxhdpi (192, adaptive 432)
            var densities = new[] {
                new { Name = "mipmap-mdpi", LegacySize = 48, AdaptiveSize = 108 },
                new { Name = "mipmap-hdpi", LegacySize = 72, AdaptiveSize = 162 },
                new { Name = "mipmap-xhdpi", LegacySize = 96, AdaptiveSize = 216 },
                new { Name = "mipmap-xxhdpi", LegacySize = 144, AdaptiveSize = 324 },
                new { Name = "mipmap-xxxhdpi", LegacySize = 192, AdaptiveSize = 432 }
            };

            foreach (var d in densities) {
                string folder = Path.Combine(resDir, d.Name);
                if (!Directory.Exists(folder)) Directory.CreateDirectory(folder);

                // a) Legacy ic_launcher.png (Squircle with silver border on transparent background)
                using (Bitmap bmp = new Bitmap(d.LegacySize, d.LegacySize, PixelFormat.Format32bppArgb)) {
                    using (Graphics g = Graphics.FromImage(bmp)) {
                        g.SmoothingMode = SmoothingMode.AntiAlias;
                        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                        g.DrawImage(masterSquircle, new Rectangle(0, 0, d.LegacySize, d.LegacySize));
                    }
                    bmp.Save(Path.Combine(folder, "ic_launcher.png"), ImageFormat.Png);
                }

                // b) Legacy ic_launcher_round.png (Circular icon)
                using (Bitmap bmp = new Bitmap(d.LegacySize, d.LegacySize, PixelFormat.Format32bppArgb)) {
                    using (Graphics g = Graphics.FromImage(bmp)) {
                        g.SmoothingMode = SmoothingMode.AntiAlias;
                        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                        g.DrawImage(masterRound512, new Rectangle(0, 0, d.LegacySize, d.LegacySize));
                    }
                    bmp.Save(Path.Combine(folder, "ic_launcher_round.png"), ImageFormat.Png);
                }

                // c) Adaptive ic_launcher_foreground.png
                // In an adaptive icon of size S, the safe zone is centered with size ~ 0.68 * S
                using (Bitmap bmp = new Bitmap(d.AdaptiveSize, d.AdaptiveSize, PixelFormat.Format32bppArgb)) {
                    using (Graphics g = Graphics.FromImage(bmp)) {
                        g.SmoothingMode = SmoothingMode.AntiAlias;
                        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                        
                        int fgSize = (int)Math.Round(d.AdaptiveSize * 0.70);
                        int fgOffset = (d.AdaptiveSize - fgSize) / 2;
                        g.DrawImage(emblem, new Rectangle(fgOffset, fgOffset, fgSize, fgSize));
                    }
                    bmp.Save(Path.Combine(folder, "ic_launcher_foreground.png"), ImageFormat.Png);
                }

                Console.WriteLine("Generated assets for " + d.Name);
            }

            Console.WriteLine("All assets generated successfully.");
        }
    }
}
