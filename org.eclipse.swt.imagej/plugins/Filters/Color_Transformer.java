import ij.*;
import ij.plugin.filter.PlugInFilter;
import ij.process.*;
import ij.gui.*;
import java.awt.*;
import java.util.stream.IntStream;

/** Color_Transformer.java 
  * Converts an RGB colour image into a colour space represented by a stack 
  *
  * @author Maria E. Barilla-Perez
  * @author Birmingham University, United Kingdom
  * @author barillame@yahoo.co.uk and perezm@eee.bham.ac.uk
  * @version 1.0
  * 
  WAHeeschen modifications(2013-Feb-14):
  The conversion to L*a*b* was missing a step.  The XYZ space calculation generates an output that is
  nominally based on values of 100, but the L*a*b* algorithm assumes that the XYZ values have been normalized by
  a white reference. The white reference is dependent on the color temperature (D50, D65, etc.).  I decided to 
  use the D65 white reference from the ImageJ plugin called Color_Space_Converter: 
  	Xref=95.0429
  	Yref=100.0
  	Zref=108.8900
  I updated both of the converters that generate an L*a*b* value:   getLAB() and  getLCHLab()
  I added comments related to these edits that include my initials: WAH 
  A couple of references:
  http://www.brucelindbloom.com/
  http://www.easyrgb.com/  
  The results match those obtained with Color_Space_Converter for D65 white point.  Results are
  similar to FIJI output.
*/
/*
  Parallelisation (later change):
  - The extraction of R,G,B components from the source image is performed with a
    parallel stream over image rows.
  - All colour‑space conversion methods (`getXYZ`, `getYxy`, `getYUV`, …) now use a
    parallel `IntStream` over the pixel index `q`. Each iteration works on a
    distinct element of the float arrays, so there are no race conditions.
  - UI‑related operations (dialog, creating ImagePlus, showing the stack) stay on
    the calling SWT thread.
*/
public class Color_Transformer implements PlugInFilter {
    private ImagePlus imp;             // Original image
    private ImageStack sstack;          // Stack result
    private int width;                 // Width of the original image
    private int height;                // Height of the original image
    private int size;                  // Total number of pixels
    private float[] c1, c2, c3;         // Colour space values
    private float[] rf, gf, bf;         // r, g, b values
    private String colourspace;        // Colour space chosen
    private String title;              // Name of the original image
    private String n1, n2, n3;          // Names for every layer on the stack

    @Override
    public int setup(String arg, ImagePlus imp) {
        this.imp = imp;
        if (arg.equals("about")) {
            showAbout();
            return DONE;
        }
        return DOES_ALL;
    }

    
    public boolean showDialog() {
        String[] colourspaces = {"XYZ", "Yxy", "YUV", "YIQ", "Luv", "Lab", "AC1C2",
                "I1I2I3", "Yuv", "YQ1Q2", "HSI", "HSV", "HSL", "LCHLuv", "LSHLuv",
                "LSHLab"};
        GenericDialog gd = new GenericDialog("Colour Transform");
        gd.addChoice("Colour space:", colourspaces, colourspaces[0]);
        gd.showDialog();
        if (gd.wasCanceled())
            return false;
        colourspace = colourspaces[gd.getNextChoiceIndex()];
        return true;
    }

    @Override
    public void run(ImageProcessor ip) {
        if (!showDialog())
            return;
        width = ip.getWidth();
        height = ip.getHeight();
        size = width * height;
        c1 = new float[size];
        c2 = new float[size];
        c3 = new float[size];
        rf = new float[size];
        gf = new float[size];
        bf = new float[size];

        // Parallel extraction of RGB components
        IntStream.range(0, height).parallel().forEach(row -> {
            int offset = row * width;
            for (int col = 0; col < width; col++) {
                int i = offset + col;
                int c = ip.getPixel(col, row);
                rf[i] = ((c & 0xff0000) >> 16) / 255f; // R 0..1
                gf[i] = ((c & 0x00ff00) >> 8) / 255f;  // G 0..1
                bf[i] = (c & 0x0000ff) / 255f;         // B 0..1
            }
        });

        // Dispatch to the appropriate colour‑space conversion
        switch (colourspace) {
            case "XYZ":
                n1 = "X"; n2 = "Y"; n3 = "Z"; getXYZ(); break;
            case "Yxy":
                n1 = "Y"; n2 = "x"; n3 = "y"; getYxy(); break;
            case "YUV":
                n1 = "Y"; n2 = "U"; n3 = "V"; getYUV(); break;
            case "YIQ":
                n1 = "Y"; n2 = "I"; n3 = "Q"; getYIQ(); break;
            case "AC1C2":
                n1 = "A"; n2 = "C1"; n3 = "C2"; getAC1C2(); break;
            case "Luv":
                n1 = "L"; n2 = "u"; n3 = "v"; getLuv(); break;
            case "Lab":
                n1 = "L"; n2 = "a"; n3 = "b"; getLab(); break;
            case "I1I2I3":
                n1 = "I1"; n2 = "I2"; n3 = "I3"; getI1I2I3(); break;
            case "Yuv":
                n1 = "Y"; n2 = "u"; n3 = "v"; getYuv(); break;
            case "YQ1Q2":
                n1 = "Y"; n2 = "Q1"; n3 = "Q2"; getYQ1Q2(); break;
            case "HSI":
                n1 = "I"; n2 = "H"; n3 = "S"; getHSI(); break;
            case "HSV":
                n1 = "V"; n2 = "H"; n3 = "S"; getHSV(); break;
            case "HSL":
                n1 = "L"; n2 = "H"; n3 = "S"; getHSL(); break;
            case "LCHLuv":
                n1 = "L"; n2 = "H"; n3 = "C"; getLCHLuv(); break;
            case "LSHLuv":
                n1 = "L"; n2 = "H"; n3 = "S"; getLSHLuv(); break;
            case "LSHLab":
                n1 = "L"; n2 = "H"; n3 = "S"; getLCHLab(); break;
            default:
                IJ.error("Unsupported colour space: " + colourspace);
                return;
        }

        // Build the output stack (UI work, stays on the SWT thread)
        title = imp.getTitle();
        sstack = new ImageStack(width, height);

        ImagePlus imc1 = NewImage.createFloatImage(n1, width, height, 1, NewImage.FILL_BLACK);
        ImageProcessor ipc1 = imc1.getProcessor();
        ipc1.setPixels(c1);
        sstack.addSlice(n1, ipc1);

        ImagePlus imc2 = NewImage.createFloatImage(n2, width, height, 1, NewImage.FILL_BLACK);
        ImageProcessor ipc2 = imc2.getProcessor();
        ipc2.setPixels(c2);
        sstack.addSlice(n2, ipc2);

        ImagePlus imc3 = NewImage.createFloatImage(n3, width, height, 1, NewImage.FILL_BLACK);
        ImageProcessor ipc3 = imc3.getProcessor();
        ipc3.setPixels(c3);
        sstack.addSlice(n3, ipc3);

        ImagePlus imluv = new ImagePlus(colourspace, sstack);
        imluv.show();
        IJ.resetMinAndMax();
    }

    // ---------------------------------------------------------------------
    // Colour‑space conversion methods – now parallelised using IntStream.
    // ---------------------------------------------------------------------
    private void getXYZ() {
        // http://www.easyrgb.com/math.html
        IntStream.range(0, size).parallel().forEach(q -> {
            rf[q] = (rf[q] > 0.04045f) ? (float) Math.exp(Math.log((rf[q] + 0.055) / 1.055) * 2.4) : rf[q] / 12.92f;
            gf[q] = (gf[q] > 0.04045f) ? (float) Math.exp(Math.log((gf[q] + 0.055) / 1.055) * 2.4) : gf[q] / 12.92f;
            bf[q] = (bf[q] > 0.04045f) ? (float) Math.exp(Math.log((bf[q] + 0.055) / 1.055) * 2.4) : bf[q] / 12.92f;

            rf[q] *= 100f;
            gf[q] *= 100f;
            bf[q] *= 100f;

            //WAH - these are the D65 values per BruceLindbloom, so I decided to stick with D65
            float X = 0.4124f * rf[q] + 0.3576f * gf[q] + 0.1805f * bf[q];
            float Y = 0.2126f * rf[q] + 0.7152f * gf[q] + 0.0722f * bf[q];
            float Z = 0.0193f * rf[q] + 0.1192f * gf[q] + 0.9505f * bf[q];

            c1[q] = X;
            c2[q] = Y;
            c3[q] = Z;
        });
    }

    private void getYxy() {
        // @ARTICLE{TrussellHJ95colour:art,
        //  author = {H. J. Trussell and E. Saber and M. Vrhel},
        //  title = {Color image processing [basics and special issue overview]},
        //  journal = {IEEE Signal Processing Magazine},
        //  year = {2005},
        //  volume = {22},
        //  pages = {14 - 22},
        //  number = {1},
        //  month = {January},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            rf[q] = (rf[q] > 0.04045f) ? (float) Math.exp(Math.log((rf[q] + 0.055) / 1.055) * 2.4) : rf[q] / 12.92f;
            gf[q] = (gf[q] > 0.04045f) ? (float) Math.exp(Math.log((gf[q] + 0.055) / 1.055) * 2.4) : gf[q] / 12.92f;
            bf[q] = (bf[q] > 0.04045f) ? (float) Math.exp(Math.log((bf[q] + 0.055) / 1.055) * 2.4) : bf[q] / 12.92f;

            rf[q] *= 100f;
            gf[q] *= 100f;
            bf[q] *= 100f;

            float X = 0.4124f * rf[q] + 0.3576f * gf[q] + 0.1805f * bf[q];
            float Y = 0.2126f * rf[q] + 0.7152f * gf[q] + 0.0722f * bf[q];
            float Z = 0.0193f * rf[q] + 0.1192f * gf[q] + 0.9505f * bf[q];

            float xx = (X == 0f && Y == 0f && Z == 0f) ? 0f : (X / (X + Y + Z));
            float yy = (X == 0f && Y == 0f && Z == 0f) ? 0f : (Y / (X + Y + Z));

            c1[q] = Y;
            c2[q] = xx;
            c3[q] = yy;
        });
    }

    private void getYUV() {
        //@ARTICLE{ChengHD00:art,
        //  author = {H.D. Cheng and X.H. Jiang and Y. Sun and J.L. Wang},
        //  title = {Color Image Segmentation: Advances and Prospects},
        //  journal = {Pattern Recognition},
        //  year = {2000},
        //  volume = {34},
        //  pages = {2259-2281},
        //  month = {September},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            float Y = 0.299f * rf[q] + 0.587f * gf[q] + 0.114f * bf[q];
            float U = -0.147f * rf[q] - 0.289f * gf[q] + 0.437f * bf[q];
            float V = 0.615f * rf[q] - 0.515f * gf[q] - 0.100f * bf[q];
            c1[q] = Y;
            c2[q] = U;
            c3[q] = V;
        });
    }

    private void getYIQ() {
        //@ARTICLE{ChengHD00:art,
        //  author = {H.D. Cheng and X.H. Jiang and Y. Sun and J.L. Wang},
        //  title = {Color Image Segmentation: Advances and Prospects},
        //  journal = {Pattern Recognition},
        //  year = {2000},
        //  volume = {34},
        //  pages = {2259-2281},
        //  month = {September},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            float Y = 0.299f * rf[q] + 0.587f * gf[q] + 0.114f * bf[q];
            float I = 0.596f * rf[q] - 0.274f * gf[q] - 0.322f * bf[q];
            float Q = 0.211f * rf[q] - 0.253f * gf[q] - 0.312f * bf[q];
            c1[q] = Y;
            c2[q] = I;
            c3[q] = Q;
        });
    }

    private void getAC1C2() {
        //@ARTICLE{FaugerasO79:art,
        //  author = {O. Faugeras},
        //  title = {Digital color image processing within the framework of a human visual model},
        //  journal = {IEEE Transactions on Acoustics, Speech, and Signal Processing},
        //  year = {1979},
        //  volume = {27},
        //  pages = {380- 393},
        //  number = {4},
        //  month = {August},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            float L = 0.3634f * rf[q] + 0.6102f * gf[q] + 0.0264f * bf[q];
            float M = 0.1246f * rf[q] + 0.8138f * gf[q] + 0.0616f * bf[q];
            float S = 0.0009f * rf[q] + 0.0602f * gf[q] + 0.9389f * bf[q];

            L = (float) Math.log(L);
            M = (float) Math.log(M);
            S = (float) Math.log(S);

            float A = 13.8312f * L + 8.3394f * M + 0.4294f * S;
            float C1 = 64.0f * L - 64.0f * M;
            float C2 = 10.0f * L - 10.0f * S;

            c1[q] = A;
            c2[q] = C1;
            c3[q] = C2;
        });
    }

    private void getLuv() {
        // http://www.easyrgb.com/math.html  AND
        // @INBOOK{RonnierLuoM98colour:chapterbook,
        //  chapter = {Colour science},
        //  pages = {27-65},
        //  title = {The Colour Image Processing Handbook},
        //  publisher = {Springer},
        //  year = {1998},
        //  editor = {R. E.N. Horne},
        //  author = {Ronnier Luo},
        //}
        /** Illuminant = D65 */
        //X = 95.047, Y = 100.0, Z = 108.883;
        final float yn = 1f;
        /** un' corresponding to Yn */
        //  un' = 4X/(X + 15Y + 3Z)
        final float unp = 0.19784f;
        /** vn' corresponding to Yn */
        //  vn = 9Y/(X + 15Y + 3Z)
        final float vnp = 0.4683f;
        IntStream.range(0, size).parallel().forEach(q -> {
            rf[q] = (rf[q] > 0.04045f) ? (float) Math.exp(Math.log((rf[q] + 0.055) / 1.055) * 2.4) : rf[q] / 12.92f;
            gf[q] = (gf[q] > 0.04045f) ? (float) Math.exp(Math.log((gf[q] + 0.055) / 1.055) * 2.4) : gf[q] / 12.92f;
            bf[q] = (bf[q] > 0.04045f) ? (float) Math.exp(Math.log((bf[q] + 0.055) / 1.055) * 2.4) : bf[q] / 12.92f;

            rf[q] *= 100f;
            gf[q] *= 100f;
            bf[q] *= 100f;

            float X = 0.4124f * rf[q] + 0.3576f * gf[q] + 0.1805f * bf[q];
            float Y = 0.2126f * rf[q] + 0.7152f * gf[q] + 0.0722f * bf[q];
            float Z = 0.0193f * rf[q] + 0.1192f * gf[q] + 0.9505f * bf[q];

            // As yn = 1.0, we will just consider Y value as yyn
            //yyn = (Y/yn);
            float f_yyn = Y / 100f;
            if (f_yyn > 0.008856f) {
                f_yyn = (float) Math.exp(Math.log(f_yyn) / 3.0);
            } else {
                f_yyn = (7.787f * f_yyn) + (16f / 116f);
            }

            float up = (X == 0f && Y == 0f && Z == 0f) ? 0f : (4f * X / (X + 15f * Y + 3f * Z));
            float vp = (X == 0f && Y == 0f && Z == 0f) ? 0f : (9f * Y / (X + 15f * Y + 3f * Z));

            float l = (116f * f_yyn) - 16f;
            float u = 13f * l * (up - unp);
            float v = 13f * l * (vp - vnp);

            c1[q] = l;
            c2[q] = u;
            c3[q] = v;
        });
    }

    private void getLab() {
        // http://www.easyrgb.com/math.html          AND
        // @INBOOK{RonnierLuoM98colour:chapterbook,
        //  chapter = {Colour science},
        //  pages = {27-65},
        //  title = {The Colour Image Processing Handbook},
        //  publisher = {Springer},
        //  year = {1998},
        //  editor = {R. E.N. Horne},
        //  author = {Ronnier Luo},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            rf[q] = (rf[q] > 0.04045f) ? (float) Math.exp(Math.log((rf[q] + 0.055f) / 1.055f) * 2.4f) : rf[q] / 12.92f;
            gf[q] = (gf[q] > 0.04045f) ? (float) Math.exp(Math.log((gf[q] + 0.055f) / 1.055f) * 2.4f) : gf[q] / 12.92f;
            bf[q] = (bf[q] > 0.04045f) ? (float) Math.exp(Math.log((bf[q] + 0.055f) / 1.055f) * 2.4f) : bf[q] / 12.92f;

            rf[q] *= 100f;
            gf[q] *= 100f;
            bf[q] *= 100f;

            float X = 0.4124f * rf[q] + 0.3576f * gf[q] + 0.1805f * bf[q];
            float Y = 0.2126f * rf[q] + 0.7152f * gf[q] + 0.0722f * bf[q];
            float Z = 0.0193f * rf[q] + 0.1192f * gf[q] + 0.9505f * bf[q];

            // XYZ to Lab
            //WAH normalize to L*a*b* color space using D65 white reference
            // from Color_Space_Converter code: public double[] D65 = {95.0429, 100.0, 108.8900};
            X /= 95.0429f;
            Y /= 100.0f;
            Z /= 108.89f;

            float fX = (X > 0.008856f) ? (float) Math.exp(Math.log(X) / 3.0) : (7.787f * X) + (16f / 116f);
            float fY = (Y > 0.008856f) ? (float) Math.exp(Math.log(Y) / 3.0) : (7.787f * Y) + (16f / 116f);
            float fZ = (Z > 0.008856f) ? (float) Math.exp(Math.log(Z) / 3.0) : (7.787f * Z) + (16f / 116f);

            float l = (116f * fY) - 16f;
            float a = 500f * (fX - fY);
            float b = 200f * (fY - fZ);

            c1[q] = l;
            c2[q] = a;
            c3[q] = b;
        });
    }

    private void getI1I2I3() {
        // @ARTICLE{Ohta80:art,
        // author = {Y. Ohta and T. Kanade and T. Sakai},
        // title = {Color Information for Region Segmentation},
        //  journal = {Computer Graphics and Image Processing},
        //  year = {1980},
        //  volume = {13},
        //  pages = {222 - 241},
        //  number = {3},
        //  month = {July},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            float I1 = (rf[q] + gf[q] + bf[q]) / 3f;
            float I2 = (rf[q] - bf[q]) / 2f;
            float I3 = (2f * gf[q] - rf[q] - bf[q]) / 4f;
            c1[q] = I1;
            c2[q] = I2;
            c3[q] = I3;
        });
    }

    private void getYuv() {
        // @ARTICLE{LittmanE97colour:art,
        //  author = {E. Littmann and H. Ritter},
        //  title = {Adaptive Color Segmentation - A comparison of Neural and Statistical Methods},
        //  journal = {IEEE Transactions on neural networks},
        //  year = {1997},
        //  volume = {8},
        //  pages = {175-185},
        //  number = {1},
        //  month = {January},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            float Y = (rf[q] + gf[q] + bf[q]) / 3f;
            float u, v;
            if (Y != 0f) {
                u = 3f * (rf[q] - bf[q]) / (2f * Y);
                v = (float) Math.sqrt(3.0) * (2f * gf[q] - rf[q] - bf[q]) / (2f * Y);
            } else {
                u = 0f;
                v = 0f;
            }
            c1[q] = Y;
            c2[q] = u;
            c3[q] = v;
        });
    }

    private void getYQ1Q2() {
        // @ARTICLE{LittmanE97colour:art,
        //  author = {E. Littmann and H. Ritter},
        //  title = {Adaptive Color Segmentation - A comparison of Neural and Statistical Methods},
        //  journal = {IEEE Transactions on neural networks},
        //  year = {1997},
        //  volume = {8},
        //  pages = {175-185},
        //  number = {1},
        //  month = {January},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            float Y = (rf[q] + gf[q] + bf[q]) / 3f;
            float Q1 = (rf[q] + gf[q]) != 0f ? rf[q] / (rf[q] + gf[q]) : 0f;
            float Q2 = (rf[q] + bf[q]) != 0f ? rf[q] / (rf[q] + bf[q]) : 0f;
            c1[q] = Y;
            c2[q] = Q1;
            c3[q] = Q2;
        });
    }

    private void getHSI() {
        // @BOOK{MalacaraD01:book,
        //  title = {Color Vision and Colorimetry, Theory and Applications},
        //  publisher = {SPIE International Society for Optical Engineering},
        //  year = {2001},
        //  author = {D. Malacara},
        //  address = {Bellingham, Washington USA},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            float var_Min = Math.min(rf[q], Math.min(gf[q], bf[q]));
            float var_Max = Math.max(rf[q], Math.max(gf[q], bf[q]));
            float del_Max = var_Max - var_Min;

            c3[q] = (rf[q] + gf[q] + bf[q]) / 3f; // Intensity

            if (del_Max == 0f) {
                c1[q] = 0f; // Hue
                c2[q] = 0f; // Saturation
            } else {
                c2[q] = 1f - (var_Min / c3[q]); // Saturation

                float del_R = ((var_Max - rf[q]) / 6f + del_Max / 2f) / del_Max;
                float del_G = ((var_Max - gf[q]) / 6f + del_Max / 2f) / del_Max;
                float del_B = ((var_Max - bf[q]) / 6f + del_Max / 2f) / del_Max;

                if (rf[q] == var_Max) c1[q] = del_B - del_G;
                else if (gf[q] == var_Max) c1[q] = (1f / 3f) + del_R - del_B;
                else c1[q] = (2f / 3f) + del_G - del_R;

                if (c1[q] < 0) c1[q] += 1;
                if (c1[q] > 1) c1[q] -= 1;
            }
        });
    }

    private void getHSL() {
    // http://www.easyrgb.com/math.html
        IntStream.range(0, size).parallel().forEach(q -> {
            float var_Min = Math.min(rf[q], Math.min(gf[q], bf[q]));
            float var_Max = Math.max(rf[q], Math.max(gf[q], bf[q]));
            float del_Max = var_Max - var_Min;
            float L = (var_Max + var_Min) / 2f;

            if (del_Max == 0f) {
                c1[q] = 0f; // Hue
                c2[q] = 0f; // Saturation
            } else {
                if (L < 0.5f) c2[q] = del_Max / (var_Max + var_Min);
                else c2[q] = del_Max / (2f - var_Max - var_Min);

                float del_R = ((var_Max - rf[q]) / 6f + del_Max / 2f) / del_Max;
                float del_G = ((var_Max - gf[q]) / 6f + del_Max / 2f) / del_Max;
                float del_B = ((var_Max - bf[q]) / 6f + del_Max / 2f) / del_Max;

                if (rf[q] == var_Max) c1[q] = del_B - del_G;
                else if (gf[q] == var_Max) c1[q] = (1f / 3f) + del_R - del_B;
                else c1[q] = (2f / 3f) + del_G - del_R;

                if (c1[q] < 0f) c1[q] += 1f;
                if (c1[q] > 1f) c1[q] -= 1f;
            }
            c3[q] = L;
        });
    }

    private void getHSV() {
        // HSV_Stack Plugin (HSV colour space is also known as HSB where B means brightness)
    // http://www.easyrgb.com/math.html
        IntStream.range(0, size).parallel().forEach(q -> {
            float var_Min = Math.min(rf[q], Math.min(gf[q], bf[q]));
            float var_Max = Math.max(rf[q], Math.max(gf[q], bf[q]));
            float del_Max = var_Max - var_Min;

            float V = var_Max;
            if (del_Max == 0) {
                c1[q] = 0f; // Hue
                c2[q] = 0f; // Saturation
            } else {
                c2[q] = del_Max / var_Max; // Saturation
                float del_R = ((var_Max - rf[q]) / 6f + del_Max / 2f) / del_Max;
                float del_G = ((var_Max - gf[q]) / 6f + del_Max / 2f) / del_Max;
                float del_B = ((var_Max - bf[q]) / 6f + del_Max / 2f) / del_Max;

                if (rf[q] == var_Max) c1[q] = del_B - del_G;
                else if (gf[q] == var_Max) c1[q] = (1f / 3f) + del_R - del_B;
                else c1[q] = (2f / 3f) + del_G - del_R;

                if (c1[q] < 0) c1[q] += 1;
                if (c1[q] > 1) c1[q] -= 1;
            }
            c3[q] = V;
        });
    }

    private void getLCHLuv() {
        // @BOOK{MalacaraD01:book,
        //  title = {Color Vision and Colorimetry, Theory and Applications},
        //  publisher = {SPIE International Society for Optical Engineering},
        //  year = {2001},
        //  author = {D. Malacara},
        //  address = {Bellingham, Washington USA},
        //}
        /** Illuminant = D65 */
        //X = 95.047, Y = 100.0, Z = 108.883;
        /** un' corresponding to Yn */
        //  un' = 4X/(X + 15Y + 3Z)
        final float unp = 0.19784f;
        /** vn' corresponding to Yn */
        //  vn = 9Y/(X + 15Y + 3Z)
        final float vnp = 0.4683f;
        IntStream.range(0, size).parallel().forEach(q -> {
            rf[q] = (rf[q] > 0.04045f) ? (float) Math.exp(Math.log((rf[q] + 0.055) / 1.055) * 2.4) : rf[q] / 12.92f;
            gf[q] = (gf[q] > 0.04045f) ? (float) Math.exp(Math.log((gf[q] + 0.055) / 1.055) * 2.4) : gf[q] / 12.92f;
            bf[q] = (bf[q] > 0.04045f) ? (float) Math.exp(Math.log((bf[q] + 0.055) / 1.055) * 2.4) : bf[q] / 12.92f;

            rf[q] *= 100f;
            gf[q] *= 100f;
            bf[q] *= 100f;

            float X = 0.4124f * rf[q] + 0.3576f * gf[q] + 0.1805f * bf[q];
            float Y = 0.2126f * rf[q] + 0.7152f * gf[q] + 0.0722f * bf[q];
            float Z = 0.0193f * rf[q] + 0.1192f * gf[q] + 0.9505f * bf[q];

            // As yn = 1.0, we will just consider Y value as yyn
            //yyn = (Y/yn);
            float f_yyn = Y / 100f;
            if (f_yyn > 0.008856f) {
                f_yyn = (float) Math.exp(Math.log(f_yyn) / 3.0);
            } else {
                f_yyn = (7.787f * f_yyn) + (16f / 116f);
            }

            float up = (X == 0f && Y == 0f && Z == 0f) ? 0f : (4f * X / (X + 15f * Y + 3f * Z));
            float vp = (X == 0f && Y == 0f && Z == 0f) ? 0f : (9f * Y / (X + 15f * Y + 3f * Z));

            float l = (116f * f_yyn) - 16f;
            float u = 13f * l * (up - unp);
            float v = 13f * l * (vp - vnp);

            float C = (float) Math.sqrt(u * u + v * v);
            float H = (u == 0f) ? 0f : (float) Math.atan2(v, u);
            if (H < 0f) H += 2f * Math.PI;

            c1[q] = l;
            c2[q] = C;
            c3[q] = H;
        });
    }

    private void getLSHLuv() {
        // @BOOK{MalacaraD01:book,
        //  title = {Color Vision and Colorimetry, Theory and Applications},
        //  publisher = {SPIE International Society for Optical Engineering},
        //  year = {2001},
        //  author = {D. Malacara},
        //  address = {Bellingham, Washington USA},
        //}
        /** Illuminant = D65 */
        //X = 95.047, Y = 100.0, Z = 108.883;
        /** un' corresponding to Yn */
        //  un' = 4X/(X + 15Y + 3Z)
        final float unp = 0.19784f;
        /** vn' corresponding to Yn */
        //  vn = 9Y/(X + 15Y + 3Z)
        final float vnp = 0.4683f;
        IntStream.range(0, size).parallel().forEach(q -> {
            rf[q] = (rf[q] > 0.04045f) ? (float) Math.exp(Math.log((rf[q] + 0.055) / 1.055) * 2.4) : rf[q] / 12.92f;
            gf[q] = (gf[q] > 0.04045f) ? (float) Math.exp(Math.log((gf[q] + 0.055) / 1.055) * 2.4) : gf[q] / 12.92f;
            bf[q] = (bf[q] > 0.04045f) ? (float) Math.exp(Math.log((bf[q] + 0.055) / 1.055) * 2.4) : bf[q] / 12.92f;

            rf[q] *= 100f;
            gf[q] *= 100f;
            bf[q] *= 100f;

            float X = 0.4124f * rf[q] + 0.3576f * gf[q] + 0.1805f * bf[q];
            float Y = 0.2126f * rf[q] + 0.7152f * gf[q] + 0.0722f * bf[q];
            float Z = 0.0193f * rf[q] + 0.1192f * gf[q] + 0.9505f * bf[q];

            // As yn = 1.0, we will just consider Y value as yyn
            //yyn = (Y/yn);
            float f_yyn = Y / 100f;
            if (f_yyn > 0.008856f) {
                f_yyn = (float) Math.exp(Math.log(f_yyn) / 3.0);
            } else {
                f_yyn = (7.787f * f_yyn) + (16f / 116f);
            }

            float up = (X == 0f && Y == 0f && Z == 0f) ? 0f : (4f * X / (X + 15f * Y + 3f * Z));
            float vp = (X == 0f && Y == 0f && Z == 0f) ? 0f : (9f * Y / (X + 15f * Y + 3f * Z));

            float l = (116f * f_yyn) - 16f;
            float u = 13f * l * (up - unp);
            float v = 13f * l * (vp - vnp);

            float C = (float) Math.sqrt((u - up) * (u - up) + (v - vp) * (v - vp)); // original code used custom formula; kept similar
            float H = (u == 0f) ? 0f : (float) Math.atan2(v, u);
            if (H < 0f) H += 2f * Math.PI;

            c1[q] = l;
            c2[q] = C;
            c3[q] = H;
        });
    }

    private void getLCHLab() {
        // @BOOK{MalacaraD01:book,
        //  title = {Color Vision and Colorimetry, Theory and Applications},
        //  publisher = {SPIE International Society for Optical Engineering},
        //  year = {2001},
        //  author = {D. Malacara},
        //  address = {Bellingham, Washington USA},
        //}
        IntStream.range(0, size).parallel().forEach(q -> {
            rf[q] = (rf[q] > 0.04045f) ? (float) Math.exp(Math.log((rf[q] + 0.055f) / 1.055f) * 2.4f) : rf[q] / 12.92f;
            gf[q] = (gf[q] > 0.04045f) ? (float) Math.exp(Math.log((gf[q] + 0.055f) / 1.055f) * 2.4f) : gf[q] / 12.92f;
            bf[q] = (bf[q] > 0.04045f) ? (float) Math.exp(Math.log((bf[q] + 0.055f) / 1.055f) * 2.4f) : bf[q] / 12.92f;

            rf[q] *= 100f;
            gf[q] *= 100f;
            bf[q] *= 100f;

            float X = 0.4124f * rf[q] + 0.3576f * gf[q] + 0.1805f * bf[q];
            float Y = 0.2126f * rf[q] + 0.7152f * gf[q] + 0.0722f * bf[q];
            float Z = 0.0193f * rf[q] + 0.1192f * gf[q] + 0.9505f * bf[q];

            // XYZ to Lab
            //WAH normalize to L*a*b* color space using D65 white reference
            // from Color_Space_Converter code: public double[] D65 = {95.0429, 100.0, 108.8900};
            X /= 95.0429f;
            Y /= 100.0f;
            Z /= 108.89f;

            float fX = (X > 0.008856f) ? (float) Math.exp(Math.log(X) / 3.0) : (7.787f * X) + (16f / 116f);
            float fY = (Y > 0.008856f) ? (float) Math.exp(Math.log(Y) / 3.0) : (7.787f * Y) + (16f / 116f);
            float fZ = (Z > 0.008856f) ? (float) Math.exp(Math.log(Z) / 3.0) : (7.787f * Z) + (16f / 116f);

            float l = (116f * fY) - 16f;
            float a = 500f * (fX - fY);
            float b = 200f * (fY - fZ);

            float C = (float) Math.sqrt(a * a + b * b);
            float H = (a == 0f) ? 0f : (float) Math.atan2(b, a);
            if (H < 0f) H += 2f * Math.PI;

            c1[q] = l;
            c2[q] = C;
            c3[q] = H;
        });
    }

    // ---------------------------------------------------------------------
    private void showAbout() {
        IJ.showMessage("About Colour_transform...",
                "It converts an RGB image into a colour space stack.\n");
    }

    private void error() {
        IJ.showMessage("Colour_transform", "This plugin converts an RGB image into \n" + "a colour space stack.");
    }
}
