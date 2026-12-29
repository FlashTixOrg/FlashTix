package ma.flashtix.catalog.web;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import ma.flashtix.catalog.domain.EventPhoto;
import ma.flashtix.catalog.service.EventPhotos;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/events/{id}/photo")
public class EventPhotoController {

    private final EventPhotos photos;

    public EventPhotoController(EventPhotos photos) {
        this.photos = photos;
    }

    @GetMapping
    public ResponseEntity<byte[]> find(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt,
                                       HttpServletRequest request) {
        EventPhoto photo = photos.find(id, jwt == null ? null : jwt.getSubject(), request.isUserInRole("ADMIN"));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(photo.getContentType()))
                .body(photo.getData());
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt,
                     @RequestParam("photo") MultipartFile photo) throws IOException {
        photos.save(id, jwt.getSubject(), photo);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        photos.remove(id, jwt.getSubject());
    }
}
