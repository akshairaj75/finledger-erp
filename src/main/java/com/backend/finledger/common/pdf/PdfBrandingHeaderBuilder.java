package com.backend.finledger.common.pdf;

import com.backend.finledger.attachment.service.FileStorageService;
import com.backend.finledger.company.entity.Company;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Image;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;

import java.awt.Color;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Renders the unified FinLedger header band (Company logo + details on left, Document/Report title + subtitle/pill on right)
 * matching the clean webpage card header aesthetic.
 */
public final class PdfBrandingHeaderBuilder {

    private static final Logger log = LoggerFactory.getLogger(PdfBrandingHeaderBuilder.class);

    private PdfBrandingHeaderBuilder() {}

    public static void addDocumentHeader(
            Document document,
            Company company,
            FileStorageService fileStorageService,
            String documentTitle,
            String subtitle,
            String statusBadge
    ) {
        addDocumentHeader(document, company, fileStorageService, documentTitle, null, subtitle, statusBadge);
    }

    public static void addDocumentHeader(
            Document document,
            Company company,
            FileStorageService fileStorageService,
            String documentTitle,
            String documentTitleAr,
            String subtitle,
            String statusBadge
    ) {
        try {
            PdfPTable header = new PdfPTable(2);
            header.setWidthPercentage(100);
            header.setWidths(new float[]{55f, 45f});
            header.setSpacingAfter(12f);

            // Left: Company Logo + Legal Name + TRN / Contact
            PdfPCell leftCell = new PdfPCell();
            leftCell.setBorder(Rectangle.BOTTOM);
            leftCell.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
            leftCell.setBorderWidth(1.5f);
            leftCell.setPaddingBottom(10f);
            leftCell.setPaddingTop(0f);
            leftCell.setPaddingLeft(0f);
            leftCell.setPaddingRight(8f);
            leftCell.setVerticalAlignment(Element.ALIGN_TOP);

            Image logo = loadCompanyLogo(company, fileStorageService);
            if (logo != null) {
                logo.scaleToFit(95f, 36f);
                logo.setSpacingAfter(4f);
                leftCell.addElement(logo);
            }

            addCompanyEnglishDetails(leftCell, company);
            header.addCell(leftCell);

            // Right: Document Title, Subtitle, Optional Status Pill
            PdfPCell rightCell = new PdfPCell();
            rightCell.setBorder(Rectangle.BOTTOM);
            rightCell.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
            rightCell.setBorderWidth(1.5f);
            rightCell.setPaddingBottom(10f);
            rightCell.setPaddingTop(0f);
            rightCell.setPaddingRight(0f);
            rightCell.setPaddingLeft(8f);
            rightCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
            rightCell.setVerticalAlignment(Element.ALIGN_TOP);

            Paragraph titlePara = new Paragraph(documentTitle, FinLedgerPdfTheme.FONT_DOC_TITLE);
            titlePara.setAlignment(Element.ALIGN_RIGHT);
            titlePara.setSpacingAfter(documentTitleAr != null && !documentTitleAr.isBlank() ? 1f : 3f);
            rightCell.addElement(titlePara);

            if (documentTitleAr != null && !documentTitleAr.isBlank()) {
                PdfPTable arTitleTbl = PdfBillingHelper.rtlBlock(documentTitleAr, FinLedgerPdfTheme.FONT_AR_TITLE, Element.ALIGN_RIGHT);
                arTitleTbl.setSpacingAfter(3f);
                rightCell.addElement(arTitleTbl);
            }

            if (subtitle != null && !subtitle.isBlank()) {
                Paragraph subPara = new Paragraph(subtitle, FinLedgerPdfTheme.FONT_DOC_SUB);
                subPara.setAlignment(Element.ALIGN_RIGHT);
                subPara.setSpacingAfter(5f);
                rightCell.addElement(subPara);
            }

            if (statusBadge != null && !statusBadge.isBlank()) {
                Color[] colors = FinLedgerPdfTheme.statusColors(statusBadge);
                PdfPTable badgeWrap = new PdfPTable(1);
                badgeWrap.setWidthPercentage(35);
                badgeWrap.setHorizontalAlignment(Element.ALIGN_RIGHT);
                badgeWrap.addCell(PdfCellRenderers.createPillCell(statusBadge, colors[0], colors[1]));
                rightCell.addElement(badgeWrap);
            }

            header.addCell(rightCell);
            document.add(header);
        } catch (Exception e) {
            log.warn("Failed to render PDF branding header: {}", e.getMessage());
        }
    }

    /**
     * Renders a 3-column bilingual invoice header:
     * English company details on the left, company logo centered, and right side reserved for Arabic company details.
     */
    public static void addCenteredLogoHeader(
            Document document,
            Company company,
            FileStorageService fileStorageService
    ) {
        try {
            PdfPTable header = new PdfPTable(3);
            header.setWidthPercentage(100);
            header.setWidths(new float[]{40f, 20f, 40f});
            header.setSpacingAfter(12f);

            PdfPCell leftCell = createHeaderBandCell(0f, 6f, Element.ALIGN_LEFT, Element.ALIGN_TOP);
            addCompanyEnglishDetails(leftCell, company);
            header.addCell(leftCell);

            PdfPCell centerCell = createHeaderBandCell(4f, 4f, Element.ALIGN_CENTER, Element.ALIGN_MIDDLE);
            Image logo = loadCompanyLogo(company, fileStorageService);
            if (logo != null) {
                logo.scaleToFit(95f, 44f);
                logo.setAlignment(Element.ALIGN_CENTER);
                centerCell.addElement(logo);
            }
            header.addCell(centerCell);

            PdfPCell rightCell = createHeaderBandCell(6f, 0f, Element.ALIGN_RIGHT, Element.ALIGN_TOP);
            addCompanyArabicDetails(rightCell, company);
            header.addCell(rightCell);

            document.add(header);
        } catch (Exception e) {
            log.warn("Failed to render centered-logo PDF header: {}", e.getMessage());
        }
    }

    private static PdfPCell createHeaderBandCell(float padLeft, float padRight, int hAlign, int vAlign) {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(FinLedgerPdfTheme.BORDER_LIGHT);
        cell.setBorderWidth(1.5f);
        cell.setPaddingBottom(10f);
        cell.setPaddingTop(0f);
        cell.setPaddingLeft(padLeft);
        cell.setPaddingRight(padRight);
        cell.setHorizontalAlignment(hAlign);
        cell.setVerticalAlignment(vAlign);
        return cell;
    }

    private static void addCompanyEnglishDetails(PdfPCell cell, Company company) {
        String companyName = (company != null && company.getLegalName() != null && !company.getLegalName().isBlank())
                ? company.getLegalName() : "FinLedger ERP";
        Paragraph compPara = new Paragraph(companyName, FinLedgerPdfTheme.FONT_COMPANY);
        compPara.setSpacingAfter(2f);
        cell.addElement(compPara);

        if (company == null) return;

        List<String> metaLines = new ArrayList<>();
        if (company.getTrn() != null && !company.getTrn().isBlank()) {
            metaLines.add("VAT Number: " + company.getTrn());
        }
        if (company.getAddress() != null && !company.getAddress().isBlank()) {
            metaLines.add(company.getAddress());
        }
        StringBuilder contact = new StringBuilder();
        if (company.getEmail() != null && !company.getEmail().isBlank()) {
            contact.append(company.getEmail());
        }
        if (company.getPhone() != null && !company.getPhone().isBlank()) {
            if (!contact.isEmpty()) contact.append("  •  ");
            contact.append(company.getPhone());
        }
        if (!contact.isEmpty()) {
            metaLines.add(contact.toString());
        }
        for (String ml : metaLines) {
            Paragraph p = new Paragraph(ml, FinLedgerPdfTheme.FONT_META);
            p.setLeading(11f);
            cell.addElement(p);
        }
    }

    private static void addCompanyArabicDetails(PdfPCell cell, Company company) {
        if (company == null) return;
        boolean hasLegalAr = company.getLegalNameAr() != null && !company.getLegalNameAr().isBlank();
        boolean hasAddrAr = company.getAddressAr() != null && !company.getAddressAr().isBlank();
        if (!hasLegalAr && !hasAddrAr) return;

        if (hasLegalAr) {
            PdfPTable nameTbl = rtlLine(company.getLegalNameAr().trim(), FinLedgerPdfTheme.FONT_AR_COMPANY, 14f, 4f);
            cell.addElement(nameTbl);
        }

        if (company.getTrn() != null && !company.getTrn().isBlank()) {
            cell.addElement(rtlLine("الرقم الضريبي: " + company.getTrn().trim(), FinLedgerPdfTheme.FONT_AR_META, 12f, 2f));
        }

        if (hasAddrAr) {
            for (String line : company.getAddressAr().trim().split("\\r?\\n")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    cell.addElement(rtlLine(trimmed, FinLedgerPdfTheme.FONT_AR_META, 12f, 2f));
                }
            }
        }

        StringBuilder contact = new StringBuilder();
        if (company.getEmail() != null && !company.getEmail().isBlank()) {
            contact.append(company.getEmail());
        }
        if (company.getPhone() != null && !company.getPhone().isBlank()) {
            if (!contact.isEmpty()) contact.append("  •  ");
            contact.append(company.getPhone());
        }
        if (!contact.isEmpty()) {
            Paragraph p = new Paragraph(contact.toString(), FinLedgerPdfTheme.FONT_META);
            p.setAlignment(Element.ALIGN_RIGHT);
            p.setLeading(12f);
            p.setSpacingBefore(1f);
            cell.addElement(p);
        }
    }

    private static PdfPTable rtlLine(String text, com.lowagie.text.Font font, float leading, float spacingAfter) {
        PdfPTable t = PdfBillingHelper.rtlBlock(text, font, Element.ALIGN_RIGHT);
        PdfPCell c = t.getRow(0).getCells()[0];
        c.setLeading(leading, 0f);
        t.setSpacingAfter(spacingAfter);
        return t;
    }

    private static Image loadCompanyLogo(Company company, FileStorageService fileStorageService) {
        if (company == null || fileStorageService == null) return null;
        String logoPath = company.getLogoPath();
        if (logoPath == null || logoPath.isBlank()) return null;

        try {
            Resource resource = fileStorageService.loadAsResource(logoPath);
            if (resource == null || !resource.exists() || !resource.isReadable()) {
                return null;
            }
            try (InputStream is = resource.getInputStream()) {
                byte[] bytes = is.readAllBytes();
                if (bytes.length == 0) return null;
                return Image.getInstance(bytes);
            }
        } catch (Exception e) {
            log.debug("Could not load company logo for PDF ({}): {}", logoPath, e.getMessage());
            return null;
        }
    }
}
