using System;
using System.IO;
using System.Drawing;

public class MipmapSizes {
    public static void Run() {
        string baseDir = @"d:\AndroidStudioProjects\campfire\app\src\main\res";
        foreach (string dir in Directory.GetDirectories(baseDir, "mipmap-*")) {
            foreach (string file in Directory.GetFiles(dir, "*.*")) {
                Console.WriteLine(Path.GetFileName(dir) + "/" + Path.GetFileName(file));
            }
        }
    }
}
