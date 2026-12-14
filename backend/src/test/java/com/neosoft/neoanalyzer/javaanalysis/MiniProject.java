package com.neosoft.neoanalyzer.javaanalysis;

import java.io.IOException;
import java.nio.file.Path;

/** Mini-projet Spring écrit dans un dossier temporaire. */
final class MiniProject {
    private MiniProject() {
    }

    static final String BASE = "demo/src/main/java/com/acme/shop/";

    static void write(Path root) throws IOException {
        JavaTestSupport.write(root, BASE + "Application.java", """
                package com.acme.shop;

                @SpringBootApplication
                public class Application {
                    public static void main(String[] args) { }
                }
                """);
        JavaTestSupport.write(root, BASE + "web/OrderController.java", """
                package com.acme.shop.web;

                import com.acme.shop.service.OrderService;
                import com.acme.shop.model.Order;
                import java.util.List;

                @RestController
                @RequestMapping("/api/orders/")
                public class OrderController {
                    private final OrderService service;

                    public OrderController(OrderService service) { this.service = service; }

                    @GetMapping
                    public List<Order> list() { return service.findAll(); }

                    @GetMapping("/{id}")
                    public Order get(@PathVariable Long id) {
                        if (id == null || id < 0) { throw new IllegalArgumentException(); }
                        return service.find(id);
                    }

                    @PostMapping(path = {"", "/create"})
                    public Order create(@RequestBody CreateOrderRequest req) {
                        return service.place(new Order(req.label()));
                    }

                    @RequestMapping(value = "/any")
                    public void any() { }

                    @RequestMapping(value = "/multi", method = {RequestMethod.GET, RequestMethod.DELETE})
                    public void multi() { }

                    @GetMapping(ApiPaths.USERS)
                    public String usersConst() { return "u"; }

                    @GetMapping(Missing.USERS)
                    public String usersMissing() { return "m"; }
                }
                """);
        JavaTestSupport.write(root, BASE + "web/ApiPaths.java", """
                package com.acme.shop.web;

                public final class ApiPaths {
                    private ApiPaths() { }
                    public static final String ORDERS = "/api/orders";
                    public static final String USERS = "/api/users";
                }
                """);
        JavaTestSupport.write(root, BASE + "web/ConstController.java", """
                package com.acme.shop.web;

                import org.springframework.web.bind.annotation.GetMapping;
                import org.springframework.web.bind.annotation.RequestMapping;
                import org.springframework.web.bind.annotation.RestController;

                @RestController
                @RequestMapping(ApiPaths.ORDERS)
                public class ConstController {
                    @GetMapping("/const")
                    public String constPath() { return "c"; }
                }
                """);
        JavaTestSupport.write(root, BASE + "web/CreateOrderRequest.java", """
                package com.acme.shop.web;

                public record CreateOrderRequest(String label) { }
                """);
        JavaTestSupport.write(root, BASE + "service/OrderService.java", """
                package com.acme.shop.service;

                import com.acme.shop.model.*;
                import com.acme.shop.repo.OrderRepository;
                import java.util.List;

                @Service
                public class OrderService {
                    private final OrderRepository repo;

                    public OrderService(OrderRepository repo) { this.repo = repo; }

                    public List<Order> findAll() { return repo.findAll(); }

                    public Order find(Long id) {
                        Order o = repo.findById(id);
                        o.getLabel();
                        return o;
                    }

                    public Order place(Order o) {
                        int n = 0;
                        for (int i = 0; i < 3; i++) {
                            if (i % 2 == 0 && o != null) { n++; }
                            else if (i > 5 || n > 2) { n--; }
                        }
                        switch (n) {
                            case 1: n = 2; break;
                            case 2: n = 3; break;
                            default: break;
                        }
                        try { n = n > 0 ? n : 1; } catch (RuntimeException e) { n = 0; }
                        return repo.save(o);
                    }
                }
                """);
        JavaTestSupport.write(root, BASE + "repo/OrderRepository.java", """
                package com.acme.shop.repo;

                import com.acme.shop.model.Order;

                public interface OrderRepository extends JpaRepository<Order, Long> {
                    Order findById(Long id);
                }
                """);
        JavaTestSupport.write(root, BASE + "model/BaseEntity.java", """
                package com.acme.shop.model;

                public abstract class BaseEntity {
                    protected Long id;
                    public Long getId() { return id; }
                }
                """);
        JavaTestSupport.write(root, BASE + "model/Auditable.java", """
                package com.acme.shop.model;

                public interface Auditable { String createdBy(); }
                """);
        JavaTestSupport.write(root, BASE + "model/Status.java", """
                package com.acme.shop.model;

                public enum Status { NEW, PAID }
                """);
        JavaTestSupport.write(root, BASE + "model/Order.java", """
                package com.acme.shop.model;

                import java.util.List;

                @Entity
                public class Order extends BaseEntity implements Auditable {
                    private String label;
                    private Status status;
                    private List<Line> lines;

                    public Order(String label) { this.label = label; }
                    public String getLabel() { return label; }
                    public void setLabel(String label) { this.label = label; }
                    public String createdBy() { return "me"; }

                    public static class Line {
                        private int qty;
                    }
                }
                """);
        JavaTestSupport.write(root, "demo/src/test/java/com/acme/shop/OrderServiceTest.java", """
                package com.acme.shop;
                public class OrderServiceTest { }
                """);
        JavaTestSupport.write(root, BASE + "Broken.java", """
                package com.acme.shop;
                public class Broken {
                    void m( { }
                }
                """);
    }
}
