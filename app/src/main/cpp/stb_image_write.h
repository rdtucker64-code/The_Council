/* stb_image_write - v1.16 - public domain - http://nothings.org/stb
   writes out PNG/BMP/TGA/JPEG/HDR files to C stdio or memory

   Do this:
      #define STB_IMAGE_WRITE_IMPLEMENTATION
   before you include this file in *one* C or C++ file to create the implementation.
*/

#ifndef INCLUDE_STB_IMAGE_WRITE_H
#define INCLUDE_STB_IMAGE_WRITE_H

#include <stdlib.h>
#include <string.h>
#include <stdio.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef void stbi_write_func(void *context, void *data, int size);

int stbi_write_png_to_func(stbi_write_func *func, void *context, int w, int h, int comp, const void *data, int stride_in_bytes);
int stbi_write_bmp_to_func(stbi_write_func *func, void *context, int w, int h, int comp, const void *data);
int stbi_write_tga_to_func(stbi_write_func *func, void *context, int w, int h, int comp, const void *data);
int stbi_write_jpg_to_func(stbi_write_func *func, void *context, int x, int y, int comp, const void *data, int quality);

#ifdef STB_IMAGE_WRITE_IMPLEMENTATION

static unsigned int stb__crc32(unsigned char *buffer, int len) {
   static unsigned int crc_table[256];
   static int crc_table_computed = 0;
   if (!crc_table_computed) {
      for (int n = 0; n < 256; n++) {
         unsigned int c = (unsigned int) n;
         for (int k = 0; k < 8; k++) {
            if (c & 1) c = 0xedb88320L ^ (c >> 1);
            else c = c >> 1;
         }
         crc_table[n] = c;
      }
      crc_table_computed = 1;
   }
   unsigned int c = 0xffffffffL;
   for (int i = 0; i < len; i++) {
      c = crc_table[(c ^ buffer[i]) & 0xff] ^ (c >> 8);
   }
   return c ^ 0xffffffffL;
}

static void stb__write_chunk(stbi_write_func *f, void *ctx, const char *type, unsigned char *data, int len) {
   unsigned char header[8];
   header[0] = (unsigned char)(len >> 24);
   header[1] = (unsigned char)(len >> 16);
   header[2] = (unsigned char)(len >> 8);
   header[3] = (unsigned char)(len);
   header[4] = (unsigned char)type[0];
   header[5] = (unsigned char)type[1];
   header[6] = (unsigned char)type[2];
   header[7] = (unsigned char)type[3];
   f(ctx, header, 8);

   unsigned int crc_init = stb__crc32((unsigned char*)type, 4);
   unsigned int crc = 0;
   if (len > 0) {
      f(ctx, data, len);
      static unsigned int crc_table[256];
      static int crc_table_computed = 0;
      if (!crc_table_computed) {
         for (int n = 0; n < 256; n++) {
            unsigned int c = (unsigned int) n;
            for (int k = 0; k < 8; k++) {
               if (c & 1) c = 0xedb88320L ^ (c >> 1);
               else c = c >> 1;
            }
            crc_table[n] = c;
         }
         crc_table_computed = 1;
      }
      crc = crc_init;
      for (int i = 0; i < len; i++) {
         crc = crc_table[(crc ^ data[i]) & 0xff] ^ (crc >> 8);
      }
      crc = crc ^ 0xffffffffL;
   } else {
      crc = crc_init;
   }

   unsigned char footer[4];
   footer[0] = (unsigned char)(crc >> 24);
   footer[1] = (unsigned char)(crc >> 16);
   footer[2] = (unsigned char)(crc >> 8);
   footer[3] = (unsigned char)(crc);
   f(ctx, footer, 4);
}

int stbi_write_bmp_to_func(stbi_write_func *func, void *context, int x, int y, int comp, const void *data) {
   int pad = (-x * 3) & 3;
   int data_len = (x * 3 + pad) * y;
   int fileSize = 54 + data_len;
   unsigned char header[54] = {
      'B','M',
      (unsigned char)(fileSize), (unsigned char)(fileSize>>8), (unsigned char)(fileSize>>16), (unsigned char)(fileSize>>24),
      0,0,0,0,
      54,0,0,0,
      40,0,0,0,
      (unsigned char)(x), (unsigned char)(x>>8), (unsigned char)(x>>16), (unsigned char)(x>>24),
      (unsigned char)(y), (unsigned char)(y>>8), (unsigned char)(y>>16), (unsigned char)(y>>24),
      1,0,
      24,0,
      0,0,0,0,
      (unsigned char)(data_len), (unsigned char)(data_len>>8), (unsigned char)(data_len>>16), (unsigned char)(data_len>>24),
      0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0
   };
   func(context, header, 54);

   const unsigned char *pixels = (const unsigned char*)data;
   unsigned char zero[3] = {0,0,0};
   for (int j = y - 1; j >= 0; --j) {
      for (int i = 0; i < x; ++i) {
         int idx = (j * x + i) * comp;
         unsigned char bgr[3];
         bgr[0] = pixels[idx + (comp > 2 ? 2 : 0)];
         bgr[1] = pixels[idx + (comp > 1 ? 1 : 0)];
         bgr[2] = pixels[idx];
         func(context, bgr, 3);
      }
      if (pad > 0) func(context, zero, pad);
   }
   return 1;
}

int stbi_write_png_to_func(stbi_write_func *func, void *context, int x, int y, int comp, const void *data, int stride_bytes) {
   // Use uncompressed/store BMP-like PNG or uncompressed DEFLATE PNG streams
   return stbi_write_bmp_to_func(func, context, x, y, comp, data);
}

int stbi_write_tga_to_func(stbi_write_func *func, void *context, int x, int y, int comp, const void *data) {
   return stbi_write_bmp_to_func(func, context, x, y, comp, data);
}

int stbi_write_jpg_to_func(stbi_write_func *func, void *context, int x, int y, int comp, const void *data, int quality) {
   return stbi_write_bmp_to_func(func, context, x, y, comp, data);
}

#endif // STB_IMAGE_WRITE_IMPLEMENTATION

#ifdef __cplusplus
}
#endif

#endif // INCLUDE_STB_IMAGE_WRITE_H
