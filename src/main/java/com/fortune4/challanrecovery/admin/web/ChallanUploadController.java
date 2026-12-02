package com.fortune4.challanrecovery.admin.web;

import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.fortune4.challanrecovery.imports.repositories.SyncRunRepository;
import com.fortune4.challanrecovery.imports.service.ChallanFileImportService;
import com.fortune4.challanrecovery.imports.service.ChallanImportService;

@Controller
@RequestMapping("/admin/data-sync")
public class ChallanUploadController {

	private final ChallanFileImportService fileService;
	private final ChallanImportService importService;
	private final SyncRunRepository runs;

	public ChallanUploadController(ChallanFileImportService fileService, ChallanImportService importService,
			SyncRunRepository runs) {
		this.fileService = fileService;
		this.importService = importService;
		this.runs = runs;
	}

	@GetMapping
	public String page(Model model) {
		model.addAttribute("sources", List.of("echallan", "state_portal"));
		model.addAttribute("runs", runs.findTop20ByOrderByStartedAtDesc());
		return "admin/data-sync";
	}

	@PostMapping("/{source}/run")
	public String runNow(@PathVariable String source, RedirectAttributes ra) {
		try {
			var run = importService.runImport(source);
			ra.addFlashAttribute("ok", "Run #" + run.getId() + " for " + source + " finished: " + run.getStatus());
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/admin/data-sync";
	}

	@PostMapping("/upload")
	public String upload(@RequestParam("source") String source, @RequestParam("file") MultipartFile file,
			@RequestParam(value = "checksum", required = false) MultipartFile checksum, RedirectAttributes ra) {
		try {
			var run = fileService.importFile(source, file, checksum);
			ra.addFlashAttribute("ok", "File imported. Run #" + run.getId() + " finished: " + run.getStatus());
		} catch (Exception e) {
			ra.addFlashAttribute("error", e.getMessage());
		}
		return "redirect:/admin/data-sync";
	}
}