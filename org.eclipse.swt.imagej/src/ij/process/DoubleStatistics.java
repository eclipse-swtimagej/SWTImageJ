package ij.process;

import java.util.Arrays;

import ij.measure.Calibration;

/** 64-bit (double) image statistics, including histogram. */
public class DoubleStatistics extends ImageStatistics {

	/** Constructs an ImageStatistics object from a DoubleProcessor
	    using the standard measurement options (area, mean, mode, min and max). */
	public DoubleStatistics(ImageProcessor ip) {
		this(ip, AREA + MEAN + MODE + MIN_MAX, null);
	}

	/** Constructs a DoubleStatistics object from a DoubleProcessor
	    using the specified measurement options. */
	public DoubleStatistics(ImageProcessor ip, int mOptions, Calibration cal) {
		this.width = ip.getWidth();
		this.height = ip.getHeight();
		setup(ip, cal);
		double minT = ip.getMinThreshold();
		double minThreshold, maxThreshold;
		boolean limitToThreshold = (mOptions & LIMIT) != 0;
		if (!limitToThreshold || minT == ImageProcessor.NO_THRESHOLD) {
			minThreshold = -Double.MAX_VALUE;
			maxThreshold = Double.MAX_VALUE;
		} else {
			minThreshold = minT;
			maxThreshold = ip.getMaxThreshold();
		}
		if (limitToThreshold)
			saveThreshold(minThreshold, maxThreshold, cal);
		getStatistics(ip, minThreshold, maxThreshold);
		if ((mOptions & MODE) != 0)
			getMode();
		if ((mOptions & ELLIPSE) != 0 || (mOptions & SHAPE_DESCRIPTORS) != 0)
			fitEllipse(ip, mOptions);
		else if ((mOptions & CENTROID) != 0)
			getCentroid(ip, minThreshold, maxThreshold);
		if ((mOptions & (CENTER_OF_MASS | SKEWNESS | KURTOSIS)) != 0)
			calculateMoments(ip, minThreshold, maxThreshold);
		if ((mOptions & MEDIAN) != 0)
			getMedian(ip, minThreshold, maxThreshold);
		if ((mOptions & AREA_FRACTION) != 0)
			calculateAreaFraction(ip);
	}

	void getStatistics(ImageProcessor ip, double minThreshold, double maxThreshold) {
		double v;
		double[] pixels = (double[]) ip.getPixels();
		nBins = ip.getHistogramSize();
		histMin = ip.getHistogramMin();
		histMax = ip.getHistogramMax();
		histogram = new int[nBins];
		double sum = 0;
		double sum2 = 0;
		byte[] mask = ip.getMaskArray();

		double roiMin = Double.MAX_VALUE;
		double roiMax = -Double.MAX_VALUE;
		for (int y = ry, my = 0; y < (ry + rh); y++, my++) {
			int i = y * width + rx;
			int mi = my * rw;
			for (int x = rx; x < (rx + rw); x++) {
				if (mask == null || mask[mi++] != 0) {
					v = pixels[i];
					if (v >= minThreshold && v <= maxThreshold) {
						if (v < roiMin) roiMin = v;
						if (v > roiMax) roiMax = v;
					}
				}
				i++;
			}
		}
		min = roiMin; max = roiMax;
		if (histMin == 0.0 && histMax == 0.0) {
			histMin = min;
			histMax = max;
		} else {
			if (min < histMin) min = histMin;
			if (max > histMax) max = histMax;
		}
		binSize = (histMax - histMin) / nBins;

		/*
		 * The sums are of v - shift (shift: the minimum, a value in the data): the variance does
		 * not depend on the shift, but values with a large offset (e.g. 1e9 plus small differences)
		 * keep their precision (n * sum2 - sum * sum cancels otherwise).
		 */
		double shift = Double.isFinite(min) ? min : 0;
		double scale = nBins / (histMax - histMin);
		int index;
		pixelCount = 0;
		for (int y = ry, my = 0; y < (ry + rh); y++, my++) {
			int i = y * width + rx;
			int mi = my * rw;
			for (int x = rx; x < (rx + rw); x++) {
				if (mask == null || mask[mi++] != 0) {
					v = pixels[i];
					if (v >= minThreshold && v <= maxThreshold && v >= histMin && v <= histMax) {
						pixelCount++;
						sum += v - shift;
						sum2 += (v - shift) * (v - shift);
						index = (int) (scale * (v - histMin));
						if (index >= nBins)
							index = nBins - 1;
						histogram[index]++;
					}
				}
				i++;
			}
		}
		area = pixelCount * pw * ph;
		mean = shift + sum / pixelCount;
		umean = mean;
		calculateStdDev(pixelCount, sum, sum2);
	}

	void getMode() {
		int count;
		maxCount = 0;
		for (int i = 0; i < nBins; i++) {
			count = histogram[i];
			if (count > maxCount) {
				maxCount = count;
				mode = i;
			}
		}
		dmode = histMin + mode * binSize;
		if (binSize != 1.0)
			dmode += binSize / 2.0;
	}

	void calculateMoments(ImageProcessor ip, double minThreshold, double maxThreshold) {
		double[] pixels = (double[]) ip.getPixels();
		byte[] mask = ip.getMaskArray();
		int i, mi;
		double v, sum1 = 0.0, xsum = 0.0, ysum = 0.0;
		/* The sums of v - c (c: the mean of getStatistics()), see getStatistics() */
		double c = Double.isFinite(mean) ? mean : 0, d, d2, s1 = 0.0, s2 = 0.0, s3 = 0.0, s4 = 0.0;
		for (int y = ry, my = 0; y < (ry + rh); y++, my++) {
			i = y * width + rx;
			mi = my * rw;
			for (int x = rx; x < (rx + rw); x++) {
				if (mask == null || mask[mi++] != 0) {
					v = pixels[i] + Double.MIN_VALUE;
					if (v >= minThreshold && v <= maxThreshold) {
						sum1 += v;
						d = v - c;
						d2 = d * d;
						s1 += d;
						s2 += d2;
						s3 += d * d2;
						s4 += d2 * d2;
						xsum += x * v;
						ysum += y * v;
					}
				}
				i++;
			}
		}
		/* As ImageJ's formulas, with the mean and the sums of v - c (the central moments do not depend on c) */
		double m = s1 / pixelCount, m2 = m * m;
		double variance = s2 / pixelCount - m2;
		double sDeviation = Math.sqrt(variance);
		skewness = ((s3 - 3.0 * m * s2) / pixelCount + 2.0 * m * m2) / (variance * sDeviation);
		kurtosis = (((s4 - 4.0 * m * s3 + 6.0 * m2 * s2) / pixelCount - 3.0 * m2 * m2) / (variance * variance) - 3.0);
		xCenterOfMass = xsum / sum1 + 0.5;
		yCenterOfMass = ysum / sum1 + 0.5;
		if (cal != null) {
			xCenterOfMass = cal.getX(xCenterOfMass);
			yCenterOfMass = cal.getY(yCenterOfMass, height);
		}
	}

	void getCentroid(ImageProcessor ip, double minThreshold, double maxThreshold) {
		double[] pixels = (double[]) ip.getPixels();
		byte[] mask = ip.getMaskArray();
		double count = 0.0, xsum = 0.0, ysum = 0.0, v;
		int i, mi;
		for (int y = ry, my = 0; y < (ry + rh); y++, my++) {
			i = y * width + rx;
			mi = my * rw;
			for (int x = rx; x < (rx + rw); x++) {
				if (mask == null || mask[mi++] != 0) {
					v = pixels[i];
					if (v >= minThreshold && v <= maxThreshold) {
						count++;
						xsum += x;
						ysum += y;
					}
				}
				i++;
			}
		}
		xCentroid = xsum / count + 0.5;
		yCentroid = ysum / count + 0.5;
		if (cal != null) {
			xCentroid = cal.getX(xCentroid);
			yCentroid = cal.getY(yCentroid, height);
		}
	}

	void calculateAreaFraction(ImageProcessor ip) {
		int sum = 0;
		int total = 0;
		double t1 = ip.getMinThreshold();
		double t2 = ip.getMaxThreshold();
		double v;
		double[] pixels = (double[]) ip.getPixels();
		boolean noThresh = t1 == ImageProcessor.NO_THRESHOLD;
		byte[] mask = ip.getMaskArray();
		int i, mi;
		for (int y = ry, my = 0; y < (ry + rh); y++, my++) {
			i = y * width + rx;
			mi = my * rw;
			for (int x = rx; x < (rx + rw); x++) {
				if (mask == null || mask[mi++] != 0) {
					v = pixels[i];
					total++;
					if (noThresh) {
						if (v != 0.0) sum++;
					} else if (v >= t1 && v <= t2)
						sum++;
				}
				i++;
			}
		}
		areaFraction = sum * 100.0 / total;
	}

	void getMedian(ImageProcessor ip, double minThreshold, double maxThreshold) {
		if (pixelCount == 0) {
			median = Double.NaN;
			return;
		}
		double[] pixels = (double[]) ip.getPixels();
		double[] pixels2 = new double[pixelCount];
		byte[] mask = ip.getMaskArray();
		int i, mi;
		double v;
		int count = 0;
		for (int y = ry, my = 0; y < (ry + rh); y++, my++) {
			i = y * width + rx;
			mi = my * rw;
			for (int x = rx; x < (rx + rw); x++) {
				if (mask == null || mask[mi++] != 0) {
					v = pixels[i];
					if (v >= minThreshold && v <= maxThreshold) {
						if (count == pixels2.length) {
							median = Double.NaN;
							return;
						}
						pixels2[count++] = v;
					}
				}
				i++;
			}
		}
		Arrays.sort(pixels2);
		int middle = pixels2.length / 2;
		if ((pixels2.length & 1) == 0)
			median = (pixels2[middle - 1] + pixels2[middle]) / 2.0;
		else
			median = pixels2[middle];
	}
}