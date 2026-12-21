# Radio-Oracle race-day checklists

Use the desktop checklist for [Practice](#practice) or [Championships](#championships).
Start a fresh list for each race in a series. For menu explanations, scoring
examples and Android instructions, see [From launch to results](race-day-workflow.md).

## Practice

> Choose **Practice** for drop-in training. You can take cards without a roster
> or a start list. Set up the courses first if you want scored results.

### Prepare the session

1. [ ] **Open the Race File.** Under **Setup → Race File**, choose **New Race or Series...** or **Load Race File...**. For an existing file, open **Edit Race Details**.
2. [ ] **Check the details.** Enter the name, local start date and time, and limit in minutes. Choose the correct **Competition format** and band. Set **Competition type** to **Practice**.
3. [ ] **Save the session.** In the wizard, choose **Finished Adding Races**, review the details and select **Create**. Check that the file has no old readouts.
4. [ ] **Set up scoring.** Use **Setup → Courses → Import** or **Controls**. Verify station codes and roles. Assign courses in **Setup → Categories**. You can use custom Open categories.
5. [ ] **Prepare for arrivals.** If you have a roster, add or import it under **Setup → Competitors**. Otherwise, collect each runner's name and SI card number as they arrive.
6. [ ] **Keep a clean copy.** Choose **Save Race** and duplicate the file. Test only in a copy. The first finish readout locks control editing and course imports.

### Track starts and finishes

7. [ ] **Connect the reader.** Use a SPORTident station in **READOUT** or **SI MASTER** mode. Open **Race Ops → Readouts**. If continuous reading hasn't started, choose **Start SI**.
8. [ ] **Track departures if needed.** Read a card with no start, finish or control punches as the runner leaves. Check **Race Ops → In Forest**. This step alone leaves **Results** gray.
9. [ ] **Read each finisher's card.** Keep it seated until the read completes. An unknown card can create a competitor. Confirm the name, card number, category, time and status.
10. [ ] **Check repeat runs.** Different punches or times on the same card can add another run. Identical downloads count once. Use **Edit** to inspect a readout and **Ticket** to print a slip.

### Close the session

11. [ ] **Account for everyone.** Check all departures against returns. If you recorded starts, review **In Forest**. Follow up on anyone still out. After the last download, choose **Stop SI**.
12. [ ] **Review and share.** Check **Results** by category. After corrections, choose **Recalculate Results** and **Save Race**. Share standings or splits from **Results → Exports → Result Files**.
13. [ ] **Archive the session.** Use **Results → Exports → Export Race File Copy...**. Keep the saved Race File with the session records.

## Championships

> If **Race Ops** is gray, check the status bar. Every entrant needs a valid
> category and a drawn start. Keep the championship level selected.

### Prepare each race

1. [ ] **Open the race.** Use **Setup → Race File → New Race or Series...** or **Load Race File...**. If importing IOF CourseData in the wizard, do it first. It defaults to Classic 80m and 120 minutes.
2. [ ] **Match the bulletin.** Set **Competition type** to Regional, National or International. Verify the name, **Competition format** and band, local start date and time, and limit in minutes.
3. [ ] **Save each race.** For a series, use **Add Another Race**. Choose **Finished Adding Races**, review, then **Create**. Recheck the limit if you select National in **Edit Race Details**. It resets to 180 minutes.
4. [ ] **Verify courses.** Use **Setup → Courses → Import** or **Controls**. Check station codes, beacon and Sprint loop roles. Confirm each active category's course in **Setup → Categories**.
5. [ ] **Check awards.** For a combined championship, select **Regional and National event together** under **Race File → Settings → App Settings → Race awards**.
6. [ ] **Register all entrants.** Add or import them in **Setup → Competitors**. Verify names, unique bibs, SI numbers, category assignments and applicable **Nat'l** or **Reg.** eligibility.
7. [ ] **Assign starts.** In **Setup → Start List**, set the interval and starters per time, then **Generate Start List** or import starts. Resolve conflicts and give the list to the start crew.
8. [ ] **Check readiness.** Run **Setup → More... → Race Validator**. Confirm **Race Ops** opens. **Save Race** and duplicate the file. Even an unmatched readout locks controls and course imports.

### Run the finish

9. [ ] **Confirm the race and start time with the crew.** Connect the station in **READOUT** or **SI MASTER** mode. In **Race Ops → Readouts**, choose **Start SI** for continuous reading.
10. [ ] **Verify every finish.** Check the race, name, card, time and status. Unknown cards stay unmatched. Verify identity, select the registered competitor and choose **Assign**. Save often.
11. [ ] **Reconcile starters.** Compare **In Forest** with crew records. For confirmed non-starters, use **Readouts → Did not start** (DNS) **→ Add**. After the last download, choose **Stop SI**.

### Approve results and archive

12. [ ] **Review preliminary results.** Resolve unmatched cards and errors. After edits, use **Results → Recalculate Results**. Verify points, times, places and any **Awards Results**.
13. [ ] **Publish approved results.** Confirm a unique bib and a result or DNS for every entrant. Under **Results → Exports**, use **Result Files** for reports or **Cloudflare Website → Publish or Update Results** online.
14. [ ] **Archive the race.** Choose **Save Race**, then **Results → Exports → Export Race File Copy...**. Keep the series file and the final results with the race records.
