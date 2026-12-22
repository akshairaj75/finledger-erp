package com.backend.finledger.common.pdf;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import java.util.List;

/**
 * Shared OpenPDF layout components for FinLedger billing documents (Tax Invoices, Credit Notes, Quotations).
 */
public final class PdfBillingHelper {

    private PdfBillingHelper() {}

    public record TotalsRow(String label, String value, boolean emphasized, boolean dividerAbove) {}

    public record BilingualTotalsRow(String enLabel, String arLabel, String value, boolean emphasized, boolean dividerAbove) {}

    public record BilingualMetaRow(String enLabel, String arLabel, String value) {}

    /**
     * Wraps Arabic text in a single-cell RTL PdfPTable so OpenPDF's BidiLine + ArabicLigaturizer shape glyphs properly.
     * Note: OpenPDF swaps ALIGN_LEFT/ALIGN_RIGHT inside RUN_DIRECTION_RTL cells.
     */
    public static PdfPTable rtlBlock(String text, Font font, int visualAlignment) {
        PdfPTable t = new PdfPTable(1);
        t.setWidthPercentage(100);
        PdfPCell c = new PdfPCell(new Phrase(text != null ? text : "", font));
        c.setRunDirection(PdfWriter.RUN_DIRECTION_RTL);
        c.setHorizontalAlignment(toRtlCellAlignment(visualAlignment));
        c.setBorder(Rectangle.NO_BORDER);
        c.setPadding(0f);
        t.addCell(c);
        return t;
    }

    private static int toRtlCellAlignment(int visualAlignment) {
        if (visualAlignment == Element.ALIGN_RIGHT) return Element.ALIGN_LEFT;
        if (visualAlignment == Element.ALIGN_LEFT) return Element.ALIGN_RIGHT;
        return visualAlignment;
    }

    public static void addBilingualTwoColumnMetaCards(
            Document document,
            String leftEnTitle,
            String leftArTitle,
            List<BilingualMetaRow> leftRows,
            String rightEnTitle,
            String rightArTitle,
            List<BilingualMetaRow> rightRows
    ) throws DocumentException {
        PdfPTable outer = new PdfPTable(2);
        outer.setWidthPercentage(100);
        outer.setWidths(new float[]{60f, 40f});
        outer.setSpacingAfter(14f);

        outer.addCell(buildBilingualMetaCardCell(leftEnTitle, leftArTitle, leftRows, 0f, 6f, Element.ALIGN_LEFT));
        outer.addCell(buildBilingualMetaCardCell(rightEnTitle, rightArTitle, rightRows, 6f, 0f, Element.ALIGN_CENTER));

        document.add(outer);
    }

    /**
     * Renders the ZATCA-style 3-part document title bar: English Title (left) | Document No (center) | Arabic Title (right, RTL).
     */
    public static void addBilingualTitleBanner(
            Document document,
            String enTitle,
            String docNumber,
            String arTitle
    ) throws DocumentException {
        PdfPTable banner = new PdfPTable(3);
        banner.setWidthPercentage(100);
        banner.setWidths(new float[]{34f, 32f, 34f});
        banner.setSpacingBefore(8f);
        banner.setSpacingAfter(8f);

        PdfPCell left = new PdfPCell(new Phrase(enTitle != null ? enTitle : "", FinLedgerPdfTheme.FONT_DOC_TITLE));
        left.setBorder(Rectangle.TOP | Rectangle.BOTTOM);
        left.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
        left.setPaddingTop(6f);
        left.setPaddingBottom(6f);
        left.setHorizontalAlignment(Element.ALIGN_LEFT);
        left.setVerticalAlignment(Element.ALIGN_MIDDLE);
        banner.addCell(left);

        PdfPCell center = new PdfPCell(new Phrase(docNumber != null ? docNumber : "", FinLedgerPdfTheme.FONT_DOC_TITLE));
        center.setBorder(Rectangle.TOP | Rectangle.BOTTOM);
        center.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
        center.setPaddingTop(6f);
        center.setPaddingBottom(6f);
        center.setHorizontalAlignment(Element.ALIGN_CENTER);
        center.setVerticalAlignment(Element.ALIGN_MIDDLE);
        banner.addCell(center);

        PdfPCell right = new PdfPCell(new Phrase(arTitle != null ? arTitle : "", FinLedgerPdfTheme.FONT_AR_TITLE));
        right.setRunDirection(PdfWriter.RUN_DIRECTION_RTL);
        right.setBorder(Rectangle.TOP | Rectangle.BOTTOM);
        right.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
        right.setPaddingTop(6f);
        right.setPaddingBottom(6f);
        right.setHorizontalAlignment(Element.ALIGN_LEFT);
        right.setVerticalAlignment(Element.ALIGN_MIDDLE);
        banner.addCell(right);

        document.add(banner);
    }

    /**
     * Dark charcoal bilingual table headers (English on top, Arabic RTL below, both centered with clean spacing).
     */
    public static void addZatcaLineTableHeaders(PdfPTable table, String[] enHeaders, String[] arHeaders, int[] alignments) {
        for (int i = 0; i < enHeaders.length; i++) {
            PdfPCell cell = new PdfPCell();
            cell.setBackgroundColor(FinLedgerPdfTheme.TABLE_DARK_BG);
            cell.setBorder(Rectangle.BOX);
            cell.setBorderColor(FinLedgerPdfTheme.BORDER_MEDIUM);
            cell.setBorderWidth(0.75f);
            cell.setPaddingTop(7f);
            cell.setPaddingBottom(7f);
            cell.setPaddingLeft(5f);
            cell.setPaddingRight(5f);
            cell.setVerticalAlignment(Element.ALIGN_MIDDLE);

            Paragraph enP = new Paragraph(enHeaders[i], FinLedgerPdfTheme.FONT_TH_WHITE);
            enP.setAlignment(Element.ALIGN_CENTER);
            enP.setLeading(9.5f);
            boolean hasAr = arHeaders != null && i < arHeaders.length && arHeaders[i] != null && !arHeaders[i].isBlank();
            if (hasAr) {
                enP.setSpacingAfter(3f);
            }
            cell.addElement(enP);

            if (hasAr) {
                cell.addElement(rtlBlock(arHeaders[i], FinLedgerPdfTheme.FONT_AR_TH_WHITE, Element.ALIGN_CENTER));
            }
            table.addCell(cell);
        }
    }

    public static PdfPCell zatcaGridBodyCell(String text, Font font, int alignment, boolean shaded) {
        PdfPCell cell = new PdfPCell(new Phrase(text != null && !text.isBlank() ? text : "-", font));
        if (shaded) {
            cell.setBackgroundColor(FinLedgerPdfTheme.SURFACE_LIGHT);
        }
        cell.setBorder(Rectangle.BOX);
        cell.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
        cell.setBorderWidth(0.6f);
        cell.setPaddingTop(6f);
        cell.setPaddingBottom(6f);
        cell.setPaddingLeft(5f);
        cell.setPaddingRight(5f);
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        return cell;
    }

    public static PdfPCell zatcaBilingualItemCell(String enText, String arText, boolean shaded) {
        if (arText == null || arText.isBlank()) {
            return zatcaGridBodyCell(enText, FinLedgerPdfTheme.FONT_BODY_BOLD, Element.ALIGN_LEFT, shaded);
        }
        PdfPCell cell = new PdfPCell();
        if (shaded) {
            cell.setBackgroundColor(FinLedgerPdfTheme.SURFACE_LIGHT);
        }
        cell.setBorder(Rectangle.BOX);
        cell.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
        cell.setBorderWidth(0.6f);
        cell.setPaddingTop(6f);
        cell.setPaddingBottom(6f);
        cell.setPaddingLeft(5f);
        cell.setPaddingRight(5f);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);

        Paragraph enP = new Paragraph(enText != null && !enText.isBlank() ? enText : "-", FinLedgerPdfTheme.FONT_BODY_BOLD);
        enP.setAlignment(Element.ALIGN_LEFT);
        enP.setLeading(11f);
        cell.addElement(enP);
        cell.addElement(rtlBlock(arText, FinLedgerPdfTheme.FONT_AR_BODY, Element.ALIGN_RIGHT));
        return cell;
    }

    private static PdfPCell buildBilingualMetaCardCell(
            String enTitle,
            String arTitle,
            List<BilingualMetaRow> rows,
            float padLeft,
            float padRight,
            int valueAlignment
    ) {
        PdfPCell wrapper = new PdfPCell();
        wrapper.setBorder(Rectangle.NO_BORDER);
        wrapper.setPaddingTop(0f);
        wrapper.setPaddingBottom(0f);
        wrapper.setPaddingLeft(padLeft);
        wrapper.setPaddingRight(padRight);

        PdfPTable card = new PdfPTable(1);
        card.setWidthPercentage(100);
        PdfPCell box = new PdfPCell();
        box.setBorder(Rectangle.NO_BORDER);
        box.setPadding(10f);
        box.setCellEvent(new PdfCellRenderers.RoundedBoxCellEvent(
                FinLedgerPdfTheme.SURFACE_LIGHT, FinLedgerPdfTheme.BORDER_LIGHT, 5f, 0.85f));

        PdfPTable titleRow = new PdfPTable(2);
        titleRow.setWidthPercentage(100);
        titleRow.setSpacingAfter(5f);
        PdfPCell enTitleCell = new PdfPCell(new Phrase(enTitle, FinLedgerPdfTheme.FONT_CARD_LABEL));
        enTitleCell.setBorder(Rectangle.NO_BORDER);
        enTitleCell.setPadding(0f);
        titleRow.addCell(enTitleCell);

        PdfPCell arTitleCell = new PdfPCell(new Phrase(arTitle != null ? arTitle : "", FinLedgerPdfTheme.FONT_AR_CARD_LABEL));
        arTitleCell.setRunDirection(PdfWriter.RUN_DIRECTION_RTL);
        arTitleCell.setHorizontalAlignment(Element.ALIGN_LEFT);
        arTitleCell.setBorder(Rectangle.NO_BORDER);
        arTitleCell.setPadding(0f);
        titleRow.addCell(arTitleCell);
        box.addElement(titleRow);

        for (BilingualMetaRow row : rows) {
            if (row == null || row.value() == null || row.value().isBlank()) continue;
            String cleanValue = row.value().replaceAll("\\r?\\n+", ", ").trim();
            if ((row.enLabel() == null || row.enLabel().isBlank()) && (row.arLabel() == null || row.arLabel().isBlank())) {
                Paragraph p = new Paragraph(cleanValue, FinLedgerPdfTheme.FONT_BODY_BOLD);
                p.setLeading(12.5f);
                p.setSpacingAfter(3f);
                box.addElement(p);
            } else {
                PdfPTable rowTbl = new PdfPTable(3);
                rowTbl.setWidthPercentage(100);
                rowTbl.setWidths(valueAlignment == Element.ALIGN_CENTER
                        ? new float[]{28f, 39f, 33f}
                        : new float[]{19f, 56f, 25f});

                PdfPCell enCell = new PdfPCell(new Phrase(
                        row.enLabel() != null && !row.enLabel().isBlank() ? row.enLabel() + ":" : "",
                        FinLedgerPdfTheme.FONT_META));
                enCell.setBorder(Rectangle.BOTTOM);
                enCell.setBorderColorBottom(FinLedgerPdfTheme.SURFACE_SHADED);
                enCell.setBorderWidthBottom(0.5f);
                enCell.setPaddingTop(3f);
                enCell.setPaddingBottom(3.5f);
                enCell.setPaddingLeft(0f);
                enCell.setPaddingRight(4f);
                enCell.setHorizontalAlignment(Element.ALIGN_LEFT);
                enCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
                rowTbl.addCell(enCell);

                PdfPCell valCell = new PdfPCell(new Phrase(cleanValue, FinLedgerPdfTheme.FONT_BODY));
                valCell.setBorder(Rectangle.BOTTOM);
                valCell.setBorderColorBottom(FinLedgerPdfTheme.SURFACE_SHADED);
                valCell.setBorderWidthBottom(0.5f);
                valCell.setPaddingTop(3f);
                valCell.setPaddingBottom(3.5f);
                valCell.setPaddingLeft(4f);
                valCell.setPaddingRight(4f);
                valCell.setHorizontalAlignment(valueAlignment);
                valCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
                rowTbl.addCell(valCell);

                PdfPCell arCell = new PdfPCell(new Phrase(
                        row.arLabel() != null && !row.arLabel().isBlank() ? row.arLabel() + " :" : "",
                        FinLedgerPdfTheme.FONT_AR_META));
                arCell.setRunDirection(PdfWriter.RUN_DIRECTION_RTL);
                arCell.setHorizontalAlignment(Element.ALIGN_LEFT);
                arCell.setBorder(Rectangle.BOTTOM);
                arCell.setBorderColorBottom(FinLedgerPdfTheme.SURFACE_SHADED);
                arCell.setBorderWidthBottom(0.5f);
                arCell.setPaddingTop(3f);
                arCell.setPaddingBottom(3.5f);
                arCell.setPaddingLeft(4f);
                arCell.setPaddingRight(0f);
                arCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
                rowTbl.addCell(arCell);

                box.addElement(rowTbl);
            }
        }

        card.addCell(box);
        wrapper.addElement(card);
        return wrapper;
    }

    public static void addBilingualLineTableHeaders(PdfPTable table, String[] enHeaders, String[] arHeaders, int[] alignments) {
        for (int i = 0; i < enHeaders.length; i++) {
            PdfPCell cell = new PdfPCell();
            cell.setBackgroundColor(FinLedgerPdfTheme.SURFACE_LIGHT);
            cell.setBorder(Rectangle.BOTTOM);
            cell.setBorderColorBottom(FinLedgerPdfTheme.BORDER_MEDIUM);
            cell.setBorderWidthBottom(1.5f);
            cell.setPaddingTop(6f);
            cell.setPaddingBottom(6f);
            cell.setPaddingLeft(6f);
            cell.setPaddingRight(6f);
            cell.setVerticalAlignment(Element.ALIGN_MIDDLE);

            Paragraph enP = new Paragraph(enHeaders[i], FinLedgerPdfTheme.FONT_TH);
            enP.setAlignment(alignments[i]);
            cell.addElement(enP);

            if (arHeaders != null && i < arHeaders.length && arHeaders[i] != null && !arHeaders[i].isBlank()) {
                cell.addElement(rtlBlock(arHeaders[i], FinLedgerPdfTheme.FONT_AR_TH, alignments[i]));
            }
            table.addCell(cell);
        }
    }

    public static PdfPCell bilingualLineBodyCell(String enText, String arText, Font enFont, Font arFont, int alignment) {
        if (arText == null || arText.isBlank()) {
            return lineBodyCell(enText, enFont, alignment);
        }
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColorBottom(FinLedgerPdfTheme.SURFACE_SHADED);
        cell.setBorderWidthBottom(0.75f);
        cell.setPaddingTop(6f);
        cell.setPaddingBottom(6f);
        cell.setPaddingLeft(6f);
        cell.setPaddingRight(6f);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);

        Paragraph enP = new Paragraph(enText != null ? enText : "-", enFont);
        enP.setAlignment(alignment);
        cell.addElement(enP);
        cell.addElement(rtlBlock(arText, arFont, Element.ALIGN_RIGHT));
        return cell;
    }

    public static void addBilingualTotalsCard(Document document, List<BilingualTotalsRow> rows) throws DocumentException {
        addBilingualTotalsCard(document, rows, null, null);
    }

    public static void addBilingualTotalsCard(
            Document document,
            List<BilingualTotalsRow> rows,
            Image leftQrImage,
            String leftQrCaption
    ) throws DocumentException {
        PdfPTable inner = new PdfPTable(3);
        inner.setWidthPercentage(100);
        inner.setWidths(new float[]{36f, 38f, 26f});

        for (BilingualTotalsRow row : rows) {
            Font enFont = row.emphasized() ? FinLedgerPdfTheme.FONT_MAJOR : FinLedgerPdfTheme.FONT_BODY;
            Font arFont = row.emphasized() ? FinLedgerPdfTheme.FONT_AR_MAJOR : FinLedgerPdfTheme.FONT_AR_BODY;
            int border = row.dividerAbove() ? Rectangle.TOP : Rectangle.NO_BORDER;
            float padTop = row.dividerAbove() ? 6f : 3.5f;

            PdfPCell lbl = new PdfPCell(new Phrase(row.enLabel(), enFont));
            lbl.setBorder(border);
            lbl.setBorderColorTop(FinLedgerPdfTheme.BORDER_MEDIUM);
            lbl.setBorderWidthTop(1f);
            lbl.setPaddingTop(padTop);
            lbl.setPaddingBottom(3.5f);
            lbl.setPaddingLeft(2f);
            lbl.setPaddingRight(4f);
            inner.addCell(lbl);

            PdfPCell arLbl = new PdfPCell(new Phrase(row.arLabel() != null ? row.arLabel() : "", arFont));
            arLbl.setRunDirection(PdfWriter.RUN_DIRECTION_RTL);
            arLbl.setHorizontalAlignment(Element.ALIGN_LEFT);
            arLbl.setBorder(border);
            arLbl.setBorderColorTop(FinLedgerPdfTheme.BORDER_MEDIUM);
            arLbl.setBorderWidthTop(1f);
            arLbl.setPaddingTop(padTop);
            arLbl.setPaddingBottom(3.5f);
            arLbl.setPaddingLeft(2f);
            arLbl.setPaddingRight(4f);
            inner.addCell(arLbl);

            PdfPCell val = new PdfPCell(new Phrase(row.value(), enFont));
            val.setBorder(border);
            val.setBorderColorTop(FinLedgerPdfTheme.BORDER_MEDIUM);
            val.setBorderWidthTop(1f);
            val.setHorizontalAlignment(Element.ALIGN_RIGHT);
            val.setPaddingTop(padTop);
            val.setPaddingBottom(3.5f);
            val.setPaddingLeft(4f);
            val.setPaddingRight(2f);
            inner.addCell(val);
        }

        PdfPCell cardCell = new PdfPCell();
        cardCell.setBorder(Rectangle.NO_BORDER);
        cardCell.setPadding(10f);
        cardCell.setCellEvent(new PdfCellRenderers.RoundedBoxCellEvent(
                FinLedgerPdfTheme.SURFACE_LIGHT, FinLedgerPdfTheme.BORDER_LIGHT, 5f, 0.85f));
        cardCell.addElement(inner);

        if (leftQrImage == null) {
            PdfPTable outer = new PdfPTable(1);
            outer.setWidthPercentage(58);
            outer.setHorizontalAlignment(Element.ALIGN_RIGHT);
            outer.setSpacingBefore(12f);
            outer.addCell(cardCell);
            document.add(outer);
            return;
        }

        PdfPTable layout = new PdfPTable(2);
        layout.setWidthPercentage(100);
        layout.setWidths(new float[]{40f, 60f});
        layout.setSpacingBefore(12f);

        PdfPCell qrCell = new PdfPCell();
        qrCell.setBorder(Rectangle.NO_BORDER);
        qrCell.setPadding(4f);
        qrCell.setHorizontalAlignment(Element.ALIGN_LEFT);
        qrCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        leftQrImage.scaleToFit(96f, 96f);
        leftQrImage.setAlignment(Element.ALIGN_LEFT);
        qrCell.addElement(leftQrImage);
        if (leftQrCaption != null && !leftQrCaption.isBlank()) {
            Paragraph cap = new Paragraph(leftQrCaption, FinLedgerPdfTheme.FONT_META);
            cap.setAlignment(Element.ALIGN_LEFT);
            cap.setSpacingBefore(4f);
            qrCell.addElement(cap);
        }
        layout.addCell(qrCell);

        PdfPTable rightWrap = new PdfPTable(1);
        rightWrap.setWidthPercentage(100);
        rightWrap.addCell(cardCell);
        PdfPCell rightCell = new PdfPCell(rightWrap);
        rightCell.setBorder(Rectangle.NO_BORDER);
        rightCell.setPadding(0f);
        rightCell.setVerticalAlignment(Element.ALIGN_TOP);
        layout.addCell(rightCell);

        document.add(layout);
    }

    public static void addBilingualNotesBox(Document document, String enTitle, String arTitle, String notes) throws DocumentException {
        addBilingualNotesBox(document, enTitle, arTitle, notes, false);
    }

    public static void addBilingualNotesBox(Document document, String enTitle, String arTitle, String notes, boolean emphasized) throws DocumentException {
        addBilingualNotesBox(document, enTitle, arTitle, notes, null, emphasized);
    }

    public static void addBilingualNotesBox(
            Document document,
            String enTitle,
            String arTitle,
            String enBody,
            String arBody,
            boolean emphasized
    ) throws DocumentException {
        if ((enBody == null || enBody.isBlank()) && (arBody == null || arBody.isBlank())) return;
        PdfPTable wrap = new PdfPTable(1);
        wrap.setWidthPercentage(100);
        wrap.setSpacingBefore(14f);

        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(emphasized ? 11f : 10f);
        cell.setCellEvent(new PdfCellRenderers.RoundedBoxCellEvent(
                FinLedgerPdfTheme.SURFACE_LIGHT,
                emphasized ? FinLedgerPdfTheme.BORDER_MEDIUM : FinLedgerPdfTheme.BORDER_LIGHT,
                5f,
                emphasized ? 1.1f : 0.85f));

        PdfPTable titleRow = new PdfPTable(2);
        titleRow.setWidthPercentage(100);
        titleRow.setSpacingAfter(emphasized ? 5f : 4f);
        PdfPCell enCell = new PdfPCell(new Phrase(enTitle, FinLedgerPdfTheme.FONT_CARD_LABEL));
        enCell.setBorder(Rectangle.NO_BORDER);
        enCell.setPadding(0f);
        titleRow.addCell(enCell);

        PdfPCell arCell = new PdfPCell(new Phrase(arTitle != null ? arTitle : "", FinLedgerPdfTheme.FONT_AR_CARD_LABEL));
        arCell.setRunDirection(PdfWriter.RUN_DIRECTION_RTL);
        arCell.setHorizontalAlignment(Element.ALIGN_LEFT);
        arCell.setBorder(Rectangle.NO_BORDER);
        arCell.setPadding(0f);
        titleRow.addCell(arCell);
        cell.addElement(titleRow);

        if (enBody != null && !enBody.isBlank()) {
            Paragraph body = new Paragraph(enBody, emphasized ? FinLedgerPdfTheme.FONT_MAJOR : FinLedgerPdfTheme.FONT_BODY);
            if (emphasized) {
                body.setLeading(14f);
            }
            if (arBody != null && !arBody.isBlank()) {
                body.setSpacingAfter(8f);
            }
            cell.addElement(body);
        }

        if (arBody != null && !arBody.isBlank()) {
            Font arFont = emphasized ? FinLedgerPdfTheme.FONT_AR_MAJOR : FinLedgerPdfTheme.FONT_AR_BODY;
            PdfPTable arTbl = rtlBlock(arBody, arFont, Element.ALIGN_RIGHT);
            arTbl.setSpacingBefore(2f);
            cell.addElement(arTbl);
        }

        wrap.addCell(cell);
        document.add(wrap);
    }

    public static void addTwoColumnMetaCards(
            Document document,
            String leftTitle,
            List<String[]> leftRows,
            String rightTitle,
            List<String[]> rightRows
    ) throws DocumentException {
        PdfPTable outer = new PdfPTable(2);
        outer.setWidthPercentage(100);
        outer.setWidths(new float[]{50f, 50f});
        outer.setSpacingAfter(14f);

        outer.addCell(buildMetaCardCell(leftTitle, leftRows, 0f, 6f));
        outer.addCell(buildMetaCardCell(rightTitle, rightRows, 6f, 0f));

        document.add(outer);
    }

    private static PdfPCell buildMetaCardCell(String title, List<String[]> rows, float padLeft, float padRight) {
        PdfPCell wrapper = new PdfPCell();
        wrapper.setBorder(Rectangle.NO_BORDER);
        wrapper.setPaddingTop(0f);
        wrapper.setPaddingBottom(0f);
        wrapper.setPaddingLeft(padLeft);
        wrapper.setPaddingRight(padRight);

        PdfPTable card = new PdfPTable(1);
        card.setWidthPercentage(100);
        PdfPCell box = new PdfPCell();
        box.setBorder(Rectangle.NO_BORDER);
        box.setPadding(10f);
        box.setCellEvent(new PdfCellRenderers.RoundedBoxCellEvent(
                FinLedgerPdfTheme.SURFACE_LIGHT, FinLedgerPdfTheme.BORDER_LIGHT, 5f, 0.85f));

        Paragraph hdr = new Paragraph(title, FinLedgerPdfTheme.FONT_CARD_LABEL);
        hdr.setSpacingAfter(5f);
        box.addElement(hdr);

        for (String[] pair : rows) {
            if (pair == null || pair.length == 0) continue;
            if (pair.length == 1) {
                Paragraph p = new Paragraph(pair[0], FinLedgerPdfTheme.FONT_BODY);
                p.setLeading(12f);
                box.addElement(p);
            } else {
                String label = pair[0];
                String value = pair[1];
                if (value == null || value.isBlank()) continue;
                Phrase phrase = new Phrase();
                if (label != null && !label.isBlank()) {
                    phrase.add(new com.lowagie.text.Chunk(label + ": ", FinLedgerPdfTheme.FONT_META));
                    phrase.add(new com.lowagie.text.Chunk(value, FinLedgerPdfTheme.FONT_BODY_BOLD));
                } else {
                    phrase.add(new com.lowagie.text.Chunk(value, FinLedgerPdfTheme.FONT_BODY_BOLD));
                }
                Paragraph p = new Paragraph(phrase);
                p.setLeading(12.5f);
                box.addElement(p);
            }
        }

        card.addCell(box);
        wrapper.addElement(card);
        return wrapper;
    }

    public static void addLineTableHeaders(PdfPTable table, String[] headers, int[] alignments) {
        for (int i = 0; i < headers.length; i++) {
            PdfPCell cell = new PdfPCell(new Phrase(headers[i], FinLedgerPdfTheme.FONT_TH));
            cell.setBackgroundColor(FinLedgerPdfTheme.SURFACE_LIGHT);
            cell.setBorder(Rectangle.BOTTOM);
            cell.setBorderColorBottom(FinLedgerPdfTheme.BORDER_MEDIUM);
            cell.setBorderWidthBottom(1.5f);
            cell.setPaddingTop(7f);
            cell.setPaddingBottom(7f);
            cell.setPaddingLeft(6f);
            cell.setPaddingRight(6f);
            cell.setHorizontalAlignment(alignments[i]);
            cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
            table.addCell(cell);
        }
    }

    public static PdfPCell lineBodyCell(String text, Font font, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text != null ? text : "-", font));
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColorBottom(FinLedgerPdfTheme.SURFACE_SHADED);
        cell.setBorderWidthBottom(0.75f);
        cell.setPaddingTop(6f);
        cell.setPaddingBottom(6f);
        cell.setPaddingLeft(6f);
        cell.setPaddingRight(6f);
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        return cell;
    }

    public static void addTotalsCard(Document document, List<TotalsRow> rows) throws DocumentException {
        PdfPTable outer = new PdfPTable(1);
        outer.setWidthPercentage(44);
        outer.setHorizontalAlignment(Element.ALIGN_RIGHT);
        outer.setSpacingBefore(12f);

        PdfPCell cardCell = new PdfPCell();
        cardCell.setBorder(Rectangle.NO_BORDER);
        cardCell.setPadding(10f);
        cardCell.setCellEvent(new PdfCellRenderers.RoundedBoxCellEvent(
                FinLedgerPdfTheme.SURFACE_LIGHT, FinLedgerPdfTheme.BORDER_LIGHT, 5f, 0.85f));

        PdfPTable inner = new PdfPTable(2);
        inner.setWidthPercentage(100);
        inner.setWidths(new float[]{52f, 48f});

        for (TotalsRow row : rows) {
            Font font = row.emphasized() ? FinLedgerPdfTheme.FONT_MAJOR : FinLedgerPdfTheme.FONT_BODY;
            int border = row.dividerAbove() ? Rectangle.TOP : Rectangle.NO_BORDER;

            PdfPCell lbl = new PdfPCell(new Phrase(row.label(), font));
            lbl.setBorder(border);
            lbl.setBorderColorTop(FinLedgerPdfTheme.BORDER_MEDIUM);
            lbl.setBorderWidthTop(1f);
            lbl.setPaddingTop(row.dividerAbove() ? 6f : 3.5f);
            lbl.setPaddingBottom(3.5f);
            lbl.setPaddingLeft(2f);
            lbl.setPaddingRight(4f);
            inner.addCell(lbl);

            PdfPCell val = new PdfPCell(new Phrase(row.value(), font));
            val.setBorder(border);
            val.setBorderColorTop(FinLedgerPdfTheme.BORDER_MEDIUM);
            val.setBorderWidthTop(1f);
            val.setHorizontalAlignment(Element.ALIGN_RIGHT);
            val.setPaddingTop(row.dividerAbove() ? 6f : 3.5f);
            val.setPaddingBottom(3.5f);
            val.setPaddingLeft(4f);
            val.setPaddingRight(2f);
            inner.addCell(val);
        }

        cardCell.addElement(inner);
        outer.addCell(cardCell);
        document.add(outer);
    }

    public static void addNotesBox(Document document, String title, String notes) throws DocumentException {
        if (notes == null || notes.isBlank()) return;
        PdfPTable wrap = new PdfPTable(1);
        wrap.setWidthPercentage(100);
        wrap.setSpacingBefore(14f);

        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(10f);
        cell.setCellEvent(new PdfCellRenderers.RoundedBoxCellEvent(
                FinLedgerPdfTheme.SURFACE_LIGHT, FinLedgerPdfTheme.BORDER_LIGHT, 5f, 0.85f));

        Paragraph h = new Paragraph(title, FinLedgerPdfTheme.FONT_CARD_LABEL);
        h.setSpacingAfter(3f);
        cell.addElement(h);
        cell.addElement(new Paragraph(notes, FinLedgerPdfTheme.FONT_BODY));

        wrap.addCell(cell);
        document.add(wrap);
    }
}
