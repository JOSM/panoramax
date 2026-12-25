/**
 * SPDX-FileCopyrightText: Copyright (c) 2026 Taylor Smock
 * SPDX-FileType: SOURCE
 * SPDX-License-Identifier: AGPL-3.0-or-later WITH agpl-ai-training
 */
package org.openstreetmap.josm.plugins.panoramax;

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.annotation.Nonnull;
import org.openstreetmap.josm.data.coor.ILatLon;
import org.openstreetmap.josm.data.imagery.street_level.IImageEntry;
import org.openstreetmap.josm.data.imagery.street_level.Projections;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.layer.geoimage.ImageViewerDialog;
import org.openstreetmap.josm.gui.util.GuiHelper;
import org.openstreetmap.josm.plugins.panoramax.data.PanoramaxCollection;
import org.openstreetmap.josm.plugins.panoramax.data.PanoramaxImage;
import org.openstreetmap.josm.plugins.panoramax.data.PanoramaxLink;
import org.openstreetmap.josm.tools.JosmRuntimeException;
import org.openstreetmap.josm.tools.Logging;
import org.openstreetmap.josm.tools.bugreport.BugReport;
import org.openstreetmap.josm.tools.date.DateUtils;

public class PanoramaxJosmImage implements IImageEntry<PanoramaxJosmImage> {
    private final PanoramaxImage image;
    private PanoramaxImage nextImage;
    private PanoramaxImage previousImage;
    private PanoramaxImage firstImage;
    private PanoramaxImage lastImage;

    public PanoramaxJosmImage(PanoramaxImage image) {
        this.image = image;
    }

    @Override
    public BufferedImage read(Dimension target) throws IOException {
        return PanoramaxApi.getImage(getRootApi(), this.image.collection(), this.image.id());
    }

    private void getter(IntUnaryOperator gindex, Consumer<PanoramaxImage> consumer) {
        MainApplication.worker.execute(() -> {
            final PanoramaxCollection collection = getCollection();
            if (collection != null) {
                final List<String> idIndex = collection.stream().map(PanoramaxImage::id).toList();
                final int index = idIndex.indexOf(this.image.id());
                final int useIndex = gindex.applyAsInt(index) == -10 ? collection.size() - 1 : gindex.applyAsInt(index);
                if (collection.size() > useIndex && index >= 0) {
                    PanoramaxImage img = collection.get(useIndex);
                    consumer.accept(img);
                    final PanoramaxJosmImage next = new PanoramaxJosmImage(img);
                    if (this.equals(ImageViewerDialog.getCurrentImage())) {
                        GuiHelper.runInEDT(() -> {
                            // displayImage would open the viewer again if the user closed it
                            if (ImageViewerDialog.getInstance().isDialogShowing()) {
                                ImageViewerDialog.getInstance().displayImage(this);
                            }
                        });
                    }
                    try {
                        next.read(null);
                    } catch (IOException e) {
                        Logging.trace(e); // Not super important.
                    }
                }
            }
        });
    }

    @Override
    public PanoramaxJosmImage getNextImage() {
        if (nextImage == null) {
            getter(index -> index + 1, img -> this.nextImage = img);
        }
        return nextImage == null ? null : new PanoramaxJosmImage(nextImage);
    }

    @Override
    public PanoramaxJosmImage getPreviousImage() {
        if (previousImage == null) {
            getter(index -> index - 1, img -> this.previousImage = img);
        }
        return previousImage == null ? null : new PanoramaxJosmImage(previousImage);
    }

    @Override
    public PanoramaxJosmImage getFirstImage() {
        if (firstImage == null) {
            getter(index -> 0, img -> this.firstImage = img);
        }
        return firstImage == null ? null : new PanoramaxJosmImage(firstImage);
    }

    @Override
    public PanoramaxJosmImage getLastImage() {
        if (lastImage == null) {
            getter(index -> -10, img -> this.lastImage = img);
        }
        return lastImage == null ? null : new PanoramaxJosmImage(lastImage);
    }

    @Override
    public void selectImage(ImageViewerDialog imageViewerDialog, IImageEntry<?> entry) {
        if (entry instanceof PanoramaxJosmImage pji) {
            selectImage(pji);
        }
        IImageEntry.super.selectImage(imageViewerDialog, entry);
    }

    private void selectImage(PanoramaxJosmImage pji) {
        if (pji != null && !this.equals(pji)) {
            for (PanoramaxLayer pl : MainApplication.getLayerManager().getLayersOfType(PanoramaxLayer.class)) {
                pl.imageChanged(pl, Collections.singletonList(this), Collections.singletonList(pji));
            }
        }
    }

    private PanoramaxCollection getCollection() {
        return PanoramaxApi.getCollection(getRootApi(), this.image.collection());
    }

    private String getRootApi() {
        return Arrays.stream(this.image.links()).filter(l -> "root".equals(l.rel())).map(PanoramaxLink::href)
                .map(URI::toString).findFirst().orElse(PanoramaxPreferences.getBaseApiUrl());
    }

    @Override
    public String getDisplayName() {
        final StringBuilder sb = new StringBuilder();
        boolean added = false;
        for (var provider : this.image.providers()) {
            if (added)
                sb.append(", ");
            sb.append(provider.name());
            added = true;
        }
        if (this.hasGpsTime()) {
            final Instant exif = this.getExifGpsInstant();
            sb.append(" - ");
            sb.append(DateUtils.getDateTimeFormatter(FormatStyle.SHORT, FormatStyle.MEDIUM).format(exif));
        }

        return sb.toString();
    }

    @Override
    public void setWidth(int width) {

    }

    @Override
    public void setHeight(int height) {

    }

    /**
     * Get the "File" for the image. Since this is on the network, it will not work.
     * @deprecated Use {@link #getImageURI()}
     */
    @Override
    @Deprecated
    public File getFile() {
        throw new UnsupportedOperationException("Cannot convert URI to File: " + getImageURI());
    }

    @Override
    public URI getImageURI() {
        for (var link : this.image.links()) {
            if ("via".equals(link.rel())) {
                return link.href().resolve("?focus=pic&pic=" + this.image.id());
            }
        }
        return this.image.getBestImageLink().href();
    }

    @Override
    public ILatLon getPos() {
        return this.image;
    }

    public PanoramaxImage getImage() {
        return this.image;
    }

    @Override
    public Double getSpeed() {
        // TODO: Use this.image.properties().exif().ExifGPSInfoGPSSpeedRef()?
        if (this.image.properties() != null && this.image.properties().exif() != null) {
            return parseRational64u(this.image.properties().exif().ExifGPSInfoGPSSpeed());
        }
        return null;
    }

    @Override
    public Double getElevation() {
        if (this.image.properties() != null && this.image.properties().exif() != null) {
            return parseRational64u(this.image.properties().exif().ExifGPSInfoGPSAltitude());
        }
        return null;
    }

    @Override
    public Integer getGpsDiffMode() {
        return null;
    }

    @Override
    public Integer getGps2d3dMode() {
        return null;
    }

    @Override
    public Double getExifGpsDop() {
        return null;
    }

    @Override
    public String getExifGpsDatum() {
        return null;
    }

    @Override
    public String getExifGpsProcMethod() {
        if (this.image.properties() != null && this.image.properties().exif() != null) {
            return this.image.properties().exif().ExifGPSInfoGPSProcessingMethod();
        }
        return null;
    }

    @Override
    public Double getExifImgDir() {
        if (this.image.properties() != null && this.image.properties().exif() != null) {
            // TODO use this.image.properties().exif().ExifGPSInfoGPSImgDirectionRef();
            return parseRational64u(this.image.properties().exif().ExifGPSInfoGPSImgDirection());
        }
        return null;
    }

    @Override
    public Double getExifGpsTrack() {
        return null;
    }

    @Override
    public Double getExifHPosErr() {
        return null;
    }

    @Override
    public boolean hasExifTime() {
        if (this.image.properties() != null && this.image.properties().exif() != null) {
            return this.image.properties().exif().ExifImageDateTime() != null;
        }
        return false;
    }

    @Override
    public Instant getExifInstant() {
        if (this.image.properties() != null && this.image.properties().exif() != null) {
            return parseDateTime(this.image.properties().exif().ExifImageDateTime());
        }
        return null;
    }

    @Override
    public boolean hasGpsTime() {
        if (this.image.properties() != null && this.image.properties().exif() != null) {
            return this.image.properties().exif().ExifGPSInfoGPSTimeStamp() != null
                    && this.image.properties().exif().ExifGPSInfoGPSDateStamp() != null;
        }
        return false;
    }

    @Override
    public Instant getGpsInstant() {
        return this.getExifGpsInstant();
    }

    @Override
    public Instant getExifGpsInstant() {
        final Pattern exifGpxPattern = Pattern.compile("\\d{4}:\\d{2}:\\d{2}");
        final Pattern isoPattern = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
        final Pattern timePattern = Pattern.compile("^(\\d+/?\\d*)\\s*(\\d+/?\\d*)?\\s*(\\d+/?\\d*)?$");
        final DateTimeFormatter dtf;
        final String dateString = this.image.properties().exif().ExifGPSInfoGPSDateStamp();
        final String timeString = this.image.properties().exif().ExifGPSInfoGPSTimeStamp();
        if (dateString == null || timeString == null) {
            return null;
        }
        if (exifGpxPattern.matcher(dateString).matches()) {
            dtf = DateTimeFormatter.ofPattern("yyyy:MM:dd").withZone(ZoneOffset.UTC)
                    .withResolverStyle(ResolverStyle.STRICT);
        } else if (isoPattern.matcher(dateString).matches()) {
            dtf = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)
                    .withResolverStyle(ResolverStyle.STRICT);
        } else {
            // Force a bug report just in case there is a new date format I need to support.
            BugReport.intercept(new IllegalArgumentException("Could not parse non-standard exif information: " + dateString)).warn();
            return null;
        }
        try {
            final TemporalAccessor ta = dtf.parse(dateString);

            Matcher matcher;
            // If any time fields are missing, use 0 for that field.
            final double[] hhmmss = new double[3];
            if ((matcher = timePattern.matcher(timeString)).matches()) {
                for (int i = 1; i <= matcher.groupCount(); i++) {
                    if (matcher.group(i) != null) {
                        hhmmss[i - 1] = parseRational64u(matcher.group(i));
                    }
                }
            } else {
                return null;
            }
            final ZonedDateTime zdt = ZonedDateTime.of(ta.get(ChronoField.YEAR_OF_ERA),
                    ta.get(ChronoField.MONTH_OF_YEAR), ta.get(ChronoField.DAY_OF_MONTH), (int) Math.round(hhmmss[0]),
                    (int) Math.round(hhmmss[1]), (int) Math.floor(hhmmss[2]),
                    (int) (1e9 * (hhmmss[2] - Math.floor(hhmmss[2]))), ZoneOffset.UTC);
            return zdt.toInstant();
        } catch (DateTimeException e) {
            Logging.debug(e);
            return null;
        }
    }

    @Override
    public String getIptcCaption() {
        return null;
    }

    @Override
    public String getIptcHeadline() {
        return null;
    }

    @Override
    public List<String> getIptcKeywords() {
        return null; // Yes, we want to return null.
    }

    @Override
    public String getIptcObjectName() {
        return null;
    }

    @Override
    public Projections getProjectionType() {
        if (this.image.properties() != null && this.image.properties().exif() != null
                && this.image.properties().exif().XmpGPanoProjectionType() != null) {
            switch (this.image.properties().exif().XmpGPanoProjectionType().toLowerCase(Locale.ROOT)) {
            case "equirectangular":
                return Projections.EQUIRECTANGULAR;
            default: // Fall through
                throw new JosmRuntimeException(
                        "Unknown projection type: " + this.image.properties().exif().XmpGPanoProjectionType());
            }
        }
        return IImageEntry.super.getProjectionType();
    }

    private static Double parseRational64u(String value) {
        if (value != null) {
            try {
                if (value.contains("/")) {
                    String[] split = value.split("/", 2);
                    return Double.parseDouble(split[0]) / Double.parseDouble(split[1]);
                } else {
                    return Double.parseDouble(value);
                }
            } catch (NumberFormatException nfe) {
                Logging.trace(nfe);
            }
        }
        return null;
    }

    @Nonnull
    private static Instant parseDateTime(CharSequence value) {
        // TODO: is this normalized to UTC in all cases?
        final DateTimeFormatter dtf = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss").withZone(ZoneOffset.UTC);
        final ZonedDateTime zdt = ZonedDateTime.parse(value, dtf);
        return zdt.toInstant();
    }
}
