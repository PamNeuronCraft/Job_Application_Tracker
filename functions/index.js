const {setGlobalOptions} = require("firebase-functions");
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {GoogleGenerativeAI} = require("@google/generative-ai");
const axios = require("axios");
const cheerio = require("cheerio");

setGlobalOptions({maxInstances: 10});

/**
 * Lazily initializes the Gemini client using the runtime secret.
 * @return {GoogleGenerativeAI} Initialized Gemini client.
 */
function getGenAI() {
  return new GoogleGenerativeAI(process.env.GEMINI_API_KEY);
}

/**
 * Helper to safely extract JSON from AI markdown response.
 * @param {string} rawText The raw text returned from Gemini.
 * @return {object|null} The parsed JSON object or null on error.
 */
function parseJsonFromText(rawText) {
  if (!rawText) return null;
  let jsonString = rawText.trim();

  if (jsonString.includes("```json")) {
    const start = jsonString.indexOf("```json") + 7;
    jsonString = jsonString.substring(start).split("```")[0].trim();
  } else if (jsonString.includes("```")) {
    const start = jsonString.indexOf("```") + 3;
    jsonString = jsonString.substring(start).split("```")[0].trim();
  } else if (jsonString.includes("{")) {
    const firstBrace = jsonString.indexOf("{");
    const lastBrace = jsonString.lastIndexOf("}");
    if (firstBrace !== -1 && lastBrace !== -1 && lastBrace > firstBrace) {
      jsonString = jsonString.substring(firstBrace, lastBrace + 1);
    }
  }

  try {
    return JSON.parse(jsonString);
  } catch (e) {
    console.error("Failed to parse JSON from AI response:", rawText, e);
    return null;
  }
}

/**
 * Helper to clean and sanitize HTML/text input.
 * @param {string} text Raw text to clean.
 * @return {string} Sanitized string.
 */
function cleanText(text) {
  if (!text) return "";
  return text
      .replace(/<style[\s\S]*?<\/style>/gi, " ")
      .replace(/<script[\s\S]*?<\/script>/gi, " ")
      .replace(/<[^>]*>/g, " ")
      .replace(/&nbsp;/gi, " ")
      .replace(/&amp;/gi, "&")
      .replace(/\s+/g, " ")
      .trim();
}

/**
 * Helper to sanitize sender header without stripping <email@domain>.
 * @param {string} sender Raw From header value.
 * @return {string} Sanitized sender string.
 */
function cleanSenderHeader(sender) {
  if (!sender) return "";
  return String(sender).replace(/\s+/g, " ").trim().substring(0, 300);
}

/**
 * 1. Cloud Function: Extract Job Application Details from a Posting URL
 */
exports.extractJobFromUrl = onCall(
    {secrets: ["GEMINI_API_KEY"]},
    async (request) => {
      if (!request.auth) {
        throw new HttpsError("unauthenticated", "User must be authenticated.");
      }

      const {url} = request.data;
      if (!url) {
        throw new HttpsError("invalid-argument", "URL parameter is required.");
      }

      try {
        // Clean URL regex (matches https?://...)
        const cleanUrlMatch = url.match(/https?:\/\/[^\s]+/);
        const cleanUrl = cleanUrlMatch ? cleanUrlMatch[0] : url;

        // Scrape webpage text
        const pageResponse = await axios.get(cleanUrl, {
          headers: {
            "User-Agent":
              "Mozilla/5.0 (Linux; Android 10; K) " +
              "AppleWebKit/537.36 (KHTML, like Gecko) " +
              "Chrome/114.0.0.0 Mobile Safari/537.36",
          },
          timeout: 15000,
          maxRedirects: 5,
        });

        const $ = cheerio.load(pageResponse.data);
        const pageText = $("body")
            .text()
            .replace(/\s+/g, " ")
            .substring(0, 10000);

        const prompt = `
          Extract job application details from the text below.
          Return ONLY a JSON object with these keys:
          "jobName", "companyName", "description", "compensation".

          For "compensation", extract raw numeric amount and hourly or annual.
          Ignore currency symbols, but keep numeric values.
          If a range is provided, return average as a single number string.
          Do not use abbreviations like "k" (use "100000" not "100k").
          Look for "Salary Range", "Compensation", "Pay", or amounts
          followed by "/yr" or "/hr".
          Format as "50/hr" or "100000/yr".

          If a value is not found, use null.
          The "description" should be a concise summary of the role.

          Text:
          ${pageText}
        `.trim();

        const model = getGenAI().getGenerativeModel({
          model: "gemini-3.6-flash",
          generationConfig: {
            responseMimeType: "application/json",
          },
        });
        const aiResult = await model.generateContent(prompt);
        const rawText = aiResult.response.text();

        const parsedObj = parseJsonFromText(rawText);
        if (!parsedObj) {
          throw new HttpsError(
              "internal",
              "Failed to parse job details from AI response.",
          );
        }

        return parsedObj;
      } catch (error) {
        console.error("Error in extractJobFromUrl:", error);
        if (error instanceof HttpsError) throw error;
        throw new HttpsError(
            "internal",
            "Failed to extract job details: " + (error.message || error),
        );
      }
    },
);

/**
 * 2. Cloud Function: Extract Application Status Update from an Email
 */
exports.extractStatusUpdateFromEmail = onCall(
    {secrets: ["GEMINI_API_KEY"]},
    async (request) => {
      if (!request.auth) {
        throw new HttpsError("unauthenticated", "User must be authenticated.");
      }

      const {subject, emailBody, sender} = request.data;
      if (!subject && !emailBody) {
        throw new HttpsError(
            "invalid-argument",
            "Subject or emailBody is required.",
        );
      }

      try {
        const cleanSender = cleanSenderHeader(sender);
        const cleanSubject = cleanText(subject).substring(0, 500);
        const cleanBody = cleanText(emailBody).substring(0, 5000);

        const prompt = `
          Analyze the email sender, subject, and body below regarding a
          job application. Determine if it indicates a job application
          status update.

          Allowed status values for "newStatus":
          - "APPLIED": Application received / confirmation of submission.
          - "INTERVIEW": Invitation to interview, phone screen, intro call,
            job inquiry call, coding assessment, or confirmed recruiting
            meeting/booking (e.g., Microsoft Bookings, Calendly, GoodTime,
            MS Teams, Zoom, Webex, or Google Meet invite).
          - "OFFER": Formal, verbal, or contingent job offer extended,
            offer package/compensation details for an extended offer, or an
            e-signature offer letter / employment agreement (e.g., DocuSign,
            Adobe Sign, Workday, Greenhouse, Rippling). Asking about salary
            expectations or sharing a job's pay range during screening is
            NOT "OFFER".
          - "NO_OFFER": Application rejected, position filled, or decision
            not to move forward / pursue other candidates.

          Rules for extraction:
          - For "companyName", check the body, signature, subject, AND the
            "From" sender display name or email domain/subdomain (e.g.,
            "cvshealth@myworkday.com" or "bookings.cvshealth.com" ->
            "CVS Health"). Strip suffixes like "Talent Acquisition",
            "Recruiting", "Careers", "Job Inquiry", recruiter names, "®",
            or "™". If the company cannot be determined, use null.
          - For "jobTitle", extract the clean role title if present,
            omitting requisition IDs (like "R1109548", "JR122209") and
            status tags like "(Open)". Do NOT put generic meeting names
            like "Intro & Job Inquiry" as jobTitle; use null instead.
          - For "interviewDateIso", if "newStatus" is "INTERVIEW" and a
            confirmed interview start date and time are stated (respecting
            any timezone or UTC offset), return the start timestamp in
            ISO-8601 UTC format (e.g. "2026-12-08T15:00:00Z"); otherwise
            return null.
          - Promotional offers, receipts, orders, newsletters, career
            platform perks, and job alerts are NOT status updates
            ("isJobStatusUpdate": false).

          Return a JSON object with:
          - "isJobStatusUpdate": boolean
          - "companyName": string or null
          - "jobTitle": string or null
          - "newStatus": "APPLIED"|"INTERVIEW"|"OFFER"|"NO_OFFER"|null
          - "interviewDateIso": string or null
          - "confidence": number between 0.0 and 1.0

          From: ${cleanSender}
          Subject: ${cleanSubject}
          Body: ${cleanBody}
        `.trim();

        const model = getGenAI().getGenerativeModel({
          model: "gemini-3.6-flash",
          generationConfig: {
            responseMimeType: "application/json",
          },
        });

        const aiResult = await model.generateContent(prompt);
        const rawText = aiResult.response.text();
        const parsed = parseJsonFromText(rawText);

        const hasIdentifier = Boolean(parsed &&
            (parsed.companyName || parsed.jobTitle));
        if (!parsed || !parsed.isJobStatusUpdate ||
            !hasIdentifier || !parsed.newStatus) {
          return null;
        }

        let status = parsed.newStatus;
        if (status === "REJECTED") {
          status = "NO_OFFER";
        }

        const validStatuses = ["APPLIED", "INTERVIEW", "OFFER", "NO_OFFER"];
        if (!validStatuses.includes(status)) {
          return null;
        }

        const confidence = typeof parsed.confidence === "number" ?
          parsed.confidence : 0.5;

        let interviewDateIso = null;
        if (status === "INTERVIEW" &&
            typeof parsed.interviewDateIso === "string") {
          const parsedMs = Date.parse(parsed.interviewDateIso);
          if (!Number.isNaN(parsedMs)) {
            interviewDateIso = new Date(parsedMs).toISOString();
          }
        }

        return {
          companyName: parsed.companyName || null,
          jobTitle: parsed.jobTitle || null,
          newStatus: status,
          interviewDateIso: interviewDateIso,
          confidence: confidence,
        };
      } catch (error) {
        console.error("Error in extractStatusUpdateFromEmail:", error);
        if (error instanceof HttpsError) throw error;
        throw new HttpsError(
            "internal",
            "Failed to analyze status update: " + (error.message || error),
        );
      }
    },
);
